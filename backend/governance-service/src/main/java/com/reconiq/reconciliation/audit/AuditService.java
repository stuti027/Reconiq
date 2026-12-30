package com.reconiq.reconciliation.audit;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Writes audit records. Each one is hashed, linked to the record before it, and signed. */
@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    private final AuditRecordRepository auditRecordRepository;
    private final AuditChainHeadRepository chainHeadRepository;
    private final AuditRecordSigner auditRecordSigner;
    private final AuditCheckpointStore checkpoints;
    private final AuditVerifyService verifyService;
    private final TransactionTemplate transaction;
    private final TransactionTemplate separateTransaction;

    public AuditService(
            AuditRecordRepository auditRecordRepository,
            AuditChainHeadRepository chainHeadRepository,
            AuditRecordSigner auditRecordSigner,
            AuditCheckpointStore checkpoints,
            AuditVerifyService verifyService,
            PlatformTransactionManager transactionManager) {
        this.auditRecordRepository = auditRecordRepository;
        this.chainHeadRepository = chainHeadRepository;
        this.auditRecordSigner = auditRecordSigner;
        this.checkpoints = checkpoints;
        this.verifyService = verifyService;
        this.transaction = new TransactionTemplate(transactionManager);
        this.separateTransaction = new TransactionTemplate(transactionManager);
        this.separateTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public AuditRecord recordUserAction(String actor, String action) {
        AuditRecord record = new AuditRecord();
        record.setEventType("USER");
        record.setActor(actor);
        record.setAction(action);
        return append(record);
    }

    public AuditRecord recordSystemEvent(String actor, String action, String source, String details) {
        return recordSystemEvent(actor, null, action, source, details);
    }

    public AuditRecord recordSystemEvent(
            String actor, String actorRoles, String action, String source, String details) {
        AuditRecord record = new AuditRecord();
        record.setEventType("SYSTEM");
        record.setActor(actor);
        record.setActorRoles(actorRoles);
        record.setAction(action);
        record.setSource(source);
        record.setDetails(details);
        return append(record);
    }

    /** Checks one record's hash and signature. AuditVerifyService also checks its place in the chain. */
    public boolean isRecordIntact(AuditRecord record) {
        return isRecordIntact(record, auditRecordSigner);
    }

    static boolean isRecordIntact(AuditRecord record, AuditRecordSigner signer) {
        return AuditRecordHasher.createHash(record).equals(record.getRecordHash())
                && signer.verify(record.getRecordHash(), record.getRecordSignature());
    }

    /**
     * Creates the first checkpoint from the trail as it is now, and records that. The trail must pass every other check
     * first. What was deleted before this moment cannot be found out.
     */
    AuditRecord initializeCheckpoint() {
        AuditVerifyResponse trail = verifyService.verifyChain();
        if (!trail.passed()) {
            throw new IllegalStateException(
                    "The audit trail is damaged (" + trail.problem() + "), so no checkpoint was created.");
        }
        createChainHeadIfMissing();
        AuditChainHead head = chainHeadRepository.findById(AuditChainHead.ID).orElseThrow();
        checkpoints.create(head);
        return recordSystemEvent("system", "CHECKPOINT_CREATED", "governance-service",
                "recordsBefore=" + trail.checked());
    }

    private AuditRecord append(AuditRecord record) {
        if (checkpoints.isConfigured()) {
            // Without a genuine checkpoint nothing is written, not even a new chain head.
            checkpoints.read();
        }
        createChainHeadIfMissing();
        return transaction.execute(status -> {
            AuditChainHead head = chainHeadRepository.findForUpdate()
                    .orElseThrow(() -> new IllegalStateException("The audit chain head is missing"));
            // Continuing from a damaged head would sign it again and hide the damage.
            if (!head.isSignatureValid(auditRecordSigner)) {
                throw new IllegalStateException("The audit chain head was altered. Run the audit verification.");
            }
            if (checkpoints.isConfigured()) {
                // Continuing after a rollback would move the checkpoint past it and hide it.
                verifyService.requireContains(checkpoints.read(), head);
                // Behind only when writing it failed after the last event. If it still fails, this event is refused.
                checkpoints.advanceTo(head);
            }
            // The timestamp column stores microseconds. Truncating first keeps Instant.toString(), and so the
            // hash, the same after a reload.
            record.setOccurredAt(Instant.now().truncatedTo(ChronoUnit.MICROS));
            record.setSequenceNumber(head.getLastSequence() + 1);
            record.setPreviousHash(head.getLastHash());
            record.setRecordHash(AuditRecordHasher.createHash(record));
            record.setRecordSignature(auditRecordSigner.signHash(record.getRecordHash()));
            AuditRecord saved = auditRecordRepository.saveAndFlush(record);
            head.moveTo(saved.getSequenceNumber(), saved.getRecordHash(), auditRecordSigner);
            chainHeadRepository.saveAndFlush(head);
            if (checkpoints.isConfigured()) {
                advanceCheckpointAfterCommit(head);
            }
            return saved;
        });
    }

    /** Only after the commit: a checkpoint ahead of the database would look like a rollback. */
    private void advanceCheckpointAfterCommit(AuditChainHead head) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    checkpoints.advanceTo(head);
                } catch (AuditCheckpointException exception) {
                    // The event is stored. The next one is refused unless the checkpoint can catch up first.
                    log.error("The audit checkpoint was not updated after event {}", head.getLastSequence(), exception);
                }
            }
        });
    }

    /**
     * Starts the chain on the first write. Its first link is a hash over all records written before the chain
     * existed, so deleting one of those is detected too.
     */
    private void createChainHeadIfMissing() {
        if (chainHeadRepository.existsById(AuditChainHead.ID)) {
            return;
        }
        try {
            separateTransaction.executeWithoutResult(status -> {
                if (auditRecordRepository.existsBySequenceNumberIsNotNull()) {
                    // Starting again here would hide that somebody deleted the head.
                    throw new IllegalStateException("The audit chain head was deleted. Run the audit verification.");
                }
                String start = AuditRecordHasher.hashOfUnchained(
                        auditRecordRepository.findAll(Sort.by(Sort.Direction.ASC, "id")));
                chainHeadRepository.saveAndFlush(new AuditChainHead(0, start, auditRecordSigner));
            });
        } catch (DataIntegrityViolationException alreadyCreated) {
            // Another request created it first.
        }
    }
}
