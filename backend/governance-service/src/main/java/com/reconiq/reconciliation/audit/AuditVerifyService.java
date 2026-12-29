package com.reconiq.reconciliation.audit;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.reconiq.reconciliation.audit.AuditVerifyResponse.Problem;

/**
 * Read-only integrity check of the whole audit trail: every record's hash and signature, the link from each record
 * to the one before it, and the signed chain head.
 * Records are examined in ascending id order so the first failure is deterministic.
 */
@Service
public class AuditVerifyService {

    private final AuditRecordRepository auditRecordRepository;
    private final AuditChainHeadRepository chainHeadRepository;
    private final AuditRecordSigner auditRecordSigner;
    private final AuditCheckpointStore checkpoints;

    public AuditVerifyService(
            AuditRecordRepository auditRecordRepository,
            AuditChainHeadRepository chainHeadRepository,
            AuditRecordSigner auditRecordSigner,
            AuditCheckpointStore checkpoints) {
        this.auditRecordRepository = auditRecordRepository;
        this.chainHeadRepository = chainHeadRepository;
        this.auditRecordSigner = auditRecordSigner;
        this.checkpoints = checkpoints;
    }

    /**
     * The whole check. Passes only when the trail is intact and also reaches the checkpoint kept outside the database.
     * Repeatable read: the records and the head must come from the same moment, or a new event looks like damage.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AuditVerifyResponse verifyAll() {
        // Read before the database, so an event written in between cannot make the checkpoint look ahead of it.
        AuditCheckpoint checkpoint = null;
        AuditCheckpointException failure = null;
        try {
            checkpoint = checkpoints.read();
        } catch (AuditCheckpointException exception) {
            failure = exception;
        }
        AuditVerifyResponse trail = verifyChain();
        if (!trail.passed()) {
            return trail.withCheckpoint(checkpoint, trail.problem());
        }
        if (failure == null) {
            try {
                requireContains(checkpoint, chainHeadRepository.findById(AuditChainHead.ID).orElse(null));
            } catch (AuditCheckpointException exception) {
                failure = exception;
            }
        }
        return trail.withCheckpoint(checkpoint, failure == null ? null : failure.problem());
    }

    /** Fails when the database no longer holds the record the checkpoint names: it was emptied or restored. */
    void requireContains(AuditCheckpoint checkpoint, AuditChainHead head) {
        if (head == null || head.getLastSequence() < checkpoint.sequence()
                || !checkpoint.recordHash().equals(hashAt(checkpoint.sequence(), head))) {
            throw new AuditCheckpointException(Problem.HISTORY_ROLLED_BACK, "The audit trail had reached record "
                    + checkpoint.sequence() + ", but the database no longer holds it. It was emptied or restored.");
        }
    }

    private String hashAt(long sequence, AuditChainHead head) {
        if (sequence == head.getLastSequence()) {
            return head.getLastHash();
        }
        // The next record names the hash before it. That also works for 0, the start of the chain.
        return auditRecordRepository.findBySequenceNumber(sequence + 1).map(AuditRecord::getPreviousHash).orElse(null);
    }

    /** Checks the database only. It cannot tell a trail that was emptied or restored from a shorter genuine one. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    AuditVerifyResponse verifyChain() {
        AuditChainHead head = chainHeadRepository.findById(AuditChainHead.ID).orElse(null);
        List<AuditRecord> records = auditRecordRepository.findAll(Sort.by(Sort.Direction.ASC, "id"));
        Set<Long> sequences = new HashSet<>();
        records.forEach(record -> sequences.add(record.getSequenceNumber()));

        List<AuditRecord> unchained = new ArrayList<>();
        long lastSequence = 0;
        String lastHash = null;
        for (AuditRecord record : records) {
            Problem problem = null;
            if (!AuditService.isRecordIntact(record, auditRecordSigner)) {
                problem = Problem.RECORD_ALTERED;
            } else if (record.getSequenceNumber() == null) {
                // Written before the chain existed, so it cannot come after a chained record.
                problem = lastSequence > 0 ? Problem.ORDER_CHANGED : null;
                unchained.add(record);
            } else {
                long expected = lastSequence + 1;
                String expectedHash = lastSequence == 0 ? AuditRecordHasher.hashOfUnchained(unchained) : lastHash;
                if (record.getSequenceNumber() != expected) {
                    problem = sequences.contains(expected) ? Problem.ORDER_CHANGED : Problem.RECORDS_MISSING;
                } else if (!expectedHash.equals(record.getPreviousHash())) {
                    // The first link covers the older, unchained records: one of them was added or removed.
                    problem = lastSequence == 0 ? Problem.RECORDS_MISSING : Problem.LINK_BROKEN;
                }
                lastSequence = expected;
                lastHash = record.getRecordHash();
            }
            if (problem != null) {
                return result(records, head, record.getId(), problem);
            }
        }
        return result(records, head, null, headProblem(head, lastSequence, lastHash, unchained));
    }

    private Problem headProblem(
            AuditChainHead head, long lastSequence, String lastHash, List<AuditRecord> unchained) {
        if (head == null) {
            return lastSequence > 0 ? Problem.CHAIN_HEAD_INVALID : null;
        }
        if (!head.isSignatureValid(auditRecordSigner)) {
            return Problem.CHAIN_HEAD_INVALID;
        }
        if (head.getLastSequence() > lastSequence) {
            return Problem.RECORDS_MISSING;
        }
        String expectedHash = lastSequence == 0 ? AuditRecordHasher.hashOfUnchained(unchained) : lastHash;
        if (head.getLastSequence() == lastSequence && head.getLastHash().equals(expectedHash)) {
            return null;
        }
        return lastSequence == 0 ? Problem.RECORDS_MISSING : Problem.CHAIN_HEAD_INVALID;
    }

    private static AuditVerifyResponse result(
            List<AuditRecord> records, AuditChainHead head, Long firstFailedId, Problem problem) {
        return new AuditVerifyResponse(
                records.size(),
                problem == null,
                firstFailedId,
                problem,
                head == null ? null : head.getLastSequence(),
                head == null ? null : head.getLastHash(),
                null);
    }
}
