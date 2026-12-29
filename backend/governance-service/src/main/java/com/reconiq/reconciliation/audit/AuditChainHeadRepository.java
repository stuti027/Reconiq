package com.reconiq.reconciliation.audit;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import jakarta.persistence.LockModeType;

public interface AuditChainHeadRepository extends JpaRepository<AuditChainHead, Integer> {

    /** Locks the head until the transaction ends, so records are added to the chain one at a time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select head from AuditChainHead head")
    Optional<AuditChainHead> findForUpdate();
}
