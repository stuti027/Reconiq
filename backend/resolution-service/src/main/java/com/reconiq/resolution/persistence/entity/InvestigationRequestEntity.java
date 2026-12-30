package com.reconiq.resolution.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.List;

@Entity
@Table(name = "investigation_requests", schema = "resolution")
public class InvestigationRequestEntity {

    @Id
    @Column(name = "case_id", length = 100, nullable = false)
    private String caseId;

    @Column(name = "source_phase", length = 20, nullable = false)
    private String sourcePhase;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "transaction_ids", nullable = false)
    private List<String> transactionIds;

    /** Kept as JSON text: reading it into a map here would turn amounts into floating point. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "context", nullable = false)
    private String context;

    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "reopen_count", nullable = false)
    private int reopenCount;

    protected InvestigationRequestEntity() {
    }

    public InvestigationRequestEntity(
            String caseId, String sourcePhase, List<String> transactionIds, String context, int reopenCount) {
        this.caseId = caseId;
        this.sourcePhase = sourcePhase;
        this.transactionIds = transactionIds;
        this.context = context;
        this.reopenCount = reopenCount;
        this.requestedAt = Instant.now();
    }

    public String getCaseId() {
        return caseId;
    }

    public String getSourcePhase() {
        return sourcePhase;
    }

    public List<String> getTransactionIds() {
        return transactionIds;
    }

    public String getContext() {
        return context;
    }

    public int getReopenCount() {
        return reopenCount;
    }
}
