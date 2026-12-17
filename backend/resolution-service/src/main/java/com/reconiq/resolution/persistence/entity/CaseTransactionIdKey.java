package com.reconiq.resolution.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.Objects;

@Embeddable
public class CaseTransactionIdKey implements Serializable {

    @Column(name = "case_id", length = 100, nullable = false)
    private String caseId;

    @Column(name = "position", nullable = false)
    private Integer position;

    public CaseTransactionIdKey() {
    }

    public CaseTransactionIdKey(String caseId, Integer position) {
        this.caseId = caseId;
        this.position = position;
    }

    public String getCaseId() {
        return caseId;
    }

    public Integer getPosition() {
        return position;
    }

    @Override
    public boolean equals(Object object) {
        if (this == object) return true;
        if (!(object instanceof CaseTransactionIdKey that)) return false;

        return Objects.equals(caseId, that.caseId)
                && Objects.equals(position, that.position);
    }

    @Override
    public int hashCode() {
        return Objects.hash(caseId, position);
    }
}
