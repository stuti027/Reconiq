package com.reconiq.reconciliation.audit;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface AuditRecordRepository extends JpaRepository<AuditRecord, Long>, JpaSpecificationExecutor<AuditRecord> {

    boolean existsBySequenceNumberIsNotNull();

    Optional<AuditRecord> findBySequenceNumber(Long sequenceNumber);
}
