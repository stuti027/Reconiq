package com.reconiq.resolution.persistence.entity;

import com.reconiq.resolution.port.CaseState;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "cases", schema = "resolution")
public class CaseEntity {

    @Id
    @Column(name = "case_id", length = 100, nullable = false)
    private String caseId;

    @Enumerated(EnumType.STRING)
    @Column(name = "state", length = 30, nullable = false)
    private CaseState state;

    @Column(name = "discrepancy_amount", precision = 18, scale = 2, nullable = false)
    private BigDecimal discrepancyAmount;

    @Column(name = "anomaly_score", precision = 10, scale = 6, nullable = false)
    private BigDecimal anomalyScore;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @OneToMany(
            mappedBy = "caseEntity",
            cascade = CascadeType.ALL,
            orphanRemoval = true
    )
    @OrderBy("id.position ASC")
    private List<CaseTransactionIdEntity> transactionIds = new ArrayList<>();

    public CaseEntity() {
    }

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    public String getCaseId() {
        return caseId;
    }

    public void setCaseId(String caseId) {
        this.caseId = caseId;
    }

    public CaseState getState() {
        return state;
    }

    public void setState(CaseState state) {
        this.state = state;
    }

    public BigDecimal getDiscrepancyAmount() {
        return discrepancyAmount;
    }

    public void setDiscrepancyAmount(BigDecimal discrepancyAmount) {
        this.discrepancyAmount = discrepancyAmount;
    }

    public BigDecimal getAnomalyScore() {
        return anomalyScore;
    }

    public void setAnomalyScore(BigDecimal anomalyScore) {
        this.anomalyScore = anomalyScore;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public List<CaseTransactionIdEntity> getTransactionIds() {
        return transactionIds;
    }

    public void setTransactionIds(List<CaseTransactionIdEntity> transactionIds) {
        this.transactionIds.clear();

        if (transactionIds != null) {
            for (CaseTransactionIdEntity transactionId : transactionIds) {
                addTransactionId(transactionId);
            }
        }
    }

    public void addTransactionId(CaseTransactionIdEntity transactionId) {
        transactionId.setCaseEntity(this);
        this.transactionIds.add(transactionId);
    }
}
