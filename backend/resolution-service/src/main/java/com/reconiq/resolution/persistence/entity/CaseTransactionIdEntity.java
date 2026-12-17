package com.reconiq.resolution.persistence.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "case_transaction_ids", schema = "resolution")
public class CaseTransactionIdEntity {

    @EmbeddedId
    private CaseTransactionIdKey id;

    @MapsId("caseId")
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "case_id", nullable = false)
    private CaseEntity caseEntity;

    @Column(name = "transaction_id", nullable = false)
    private String transactionId;

    public CaseTransactionIdEntity() {
    }

    public CaseTransactionIdEntity(Integer position, String transactionId) {
        this.id = new CaseTransactionIdKey(null, position);
        this.transactionId = transactionId;
    }

    public CaseTransactionIdKey getId() {
        return id;
    }

    public CaseEntity getCaseEntity() {
        return caseEntity;
    }

    public void setCaseEntity(CaseEntity caseEntity) {
        this.caseEntity = caseEntity;

        if (caseEntity != null && id != null) {
            this.id = new CaseTransactionIdKey(
                    caseEntity.getCaseId(),
                    id.getPosition()
            );
        }
    }

    public Integer getPosition() {
        return id != null ? id.getPosition() : null;
    }

    public String getTransactionId() {
        return transactionId;
    }

    public void setTransactionId(String transactionId) {
        this.transactionId = transactionId;
    }
}
