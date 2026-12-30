package com.reconiq.resolution.persistence.repository;

import com.reconiq.resolution.persistence.entity.InvestigationRequestEntity;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;

public interface InvestigationRequestJpaRepository extends JpaRepository<InvestigationRequestEntity, String> {

    @Query("""
            SELECT r FROM InvestigationRequestEntity r JOIN CaseEntity c ON c.caseId = r.caseId
            WHERE r.sentAt IS NULL AND c.state IN (OPEN, INVESTIGATING)
            ORDER BY r.requestedAt, r.caseId
            """)
    List<InvestigationRequestEntity> findUnsent(Limit limit);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE InvestigationRequestEntity r SET r.sentAt = :sentAt
            WHERE r.caseId = :caseId AND r.reopenCount = :reopenCount
            """)
    void markSent(String caseId, int reopenCount, Instant sentAt);
}
