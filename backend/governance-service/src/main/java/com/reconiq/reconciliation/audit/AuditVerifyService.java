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

    public AuditVerifyService(
            AuditRecordRepository auditRecordRepository,
            AuditChainHeadRepository chainHeadRepository,
            AuditRecordSigner auditRecordSigner) {
        this.auditRecordRepository = auditRecordRepository;
        this.chainHeadRepository = chainHeadRepository;
        this.auditRecordSigner = auditRecordSigner;
    }

    /** Repeatable read: the records and the head must come from the same moment, or a new event looks like damage. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AuditVerifyResponse verifyAll() {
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
                head == null ? null : head.getLastHash());
    }
}
