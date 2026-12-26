package com.reconiq.resolution.persistence.entity;

import com.reconiq.resolution.port.CaseState;
import com.reconiq.resolution.port.ResolutionAction;
import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "workflow_history", schema = "resolution")
public class WorkflowHistoryEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "history_id")
    private Long historyId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "case_id", nullable = false)
    private CaseEntity caseEntity;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_state", length = 30)
    private CaseState fromState;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_state", length = 30, nullable = false)
    private CaseState toState;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", length = 40)
    private ResolutionAction action;

    @Column(name = "actor")
    private String actor;

    @Column(name = "reason")
    private String reason;

    @Column(name = "transitioned_at", nullable = false)
    private Instant transitionedAt;

    public WorkflowHistoryEntity() {
    }

    public Long getHistoryId() {
        return historyId;
    }

    public CaseEntity getCaseEntity() {
        return caseEntity;
    }

    public void setCaseEntity(CaseEntity caseEntity) {
        this.caseEntity = caseEntity;
    }

    public CaseState getFromState() {
        return fromState;
    }

    public void setFromState(CaseState fromState) {
        this.fromState = fromState;
    }

    public CaseState getToState() {
        return toState;
    }

    public void setToState(CaseState toState) {
        this.toState = toState;
    }

    public ResolutionAction getAction() {
        return action;
    }

    public void setAction(ResolutionAction action) {
        this.action = action;
    }

    public String getActor() {
        return actor;
    }

    public void setActor(String actor) {
        this.actor = actor;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public Instant getTransitionedAt() {
        return transitionedAt;
    }

    public void setTransitionedAt(Instant transitionedAt) {
        this.transitionedAt = transitionedAt;
    }
}
