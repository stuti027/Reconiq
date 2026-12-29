package com.reconiq.reconciliation.audit;

import java.util.List;

import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-only integrity check for every persisted audit record.
 * Records are examined in ascending id order so the first failure is deterministic.
 */
@Service
public class AuditVerifyService {

    private final AuditRecordRepository auditRecordRepository;
    private final AuditRecordSigner auditRecordSigner;

    public AuditVerifyService(
            AuditRecordRepository auditRecordRepository,
            AuditRecordSigner auditRecordSigner) {
        this.auditRecordRepository = auditRecordRepository;
        this.auditRecordSigner = auditRecordSigner;
    }

    @Transactional(readOnly = true)
    public AuditVerifyResponse verifyAll() {
        List<AuditRecord> records = auditRecordRepository.findAll(Sort.by(Sort.Direction.ASC, "id"));
        Long firstFailedId = null;
        for (AuditRecord record : records) {
            if (!isIntact(record) && firstFailedId == null) {
                firstFailedId = record.getId();
            }
        }
        return new AuditVerifyResponse(records.size(), firstFailedId == null, firstFailedId);
    }

    private boolean isIntact(AuditRecord record) {
        String recomputedHash = AuditRecordHasher.createHash(record);
        if (record.getRecordHash() == null || !recomputedHash.equals(record.getRecordHash())) {
            return false;
        }
        return auditRecordSigner.verify(record.getRecordHash(), record.getRecordSignature());
    }
}
