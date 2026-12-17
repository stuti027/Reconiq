package com.reconiq.resolution.persistence.adapter;

import com.reconiq.resolution.persistence.entity.CaseEntity;
import com.reconiq.resolution.persistence.entity.WorkflowHistoryEntity;
import com.reconiq.resolution.persistence.repository.CaseJpaRepository;
import com.reconiq.resolution.persistence.repository.WorkflowHistoryJpaRepository;
import com.reconiq.resolution.port.ResolutionHistoryPort;
import com.reconiq.resolution.port.TransitionRecord;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.util.List;

@Repository
@ConditionalOnProperty(name = "spring.datasource.url")
public class JpaResolutionHistoryAdapter implements ResolutionHistoryPort {

    private final WorkflowHistoryJpaRepository historyRepository;
    private final CaseJpaRepository caseRepository;

    public JpaResolutionHistoryAdapter(
            WorkflowHistoryJpaRepository historyRepository,
            CaseJpaRepository caseRepository) {
        this.historyRepository = historyRepository;
        this.caseRepository = caseRepository;
    }

    @Override
    @Transactional
    public void recordTransition(TransitionRecord transition) {

        CaseEntity caseEntity = caseRepository.findById(transition.caseId())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Cannot record history for unknown case: "
                                + transition.caseId()
                ));

        WorkflowHistoryEntity entity = new WorkflowHistoryEntity();

        entity.setCaseEntity(caseEntity);
        entity.setFromState(transition.fromState());
        entity.setToState(transition.toState());
        entity.setAction(transition.action());
        entity.setActor(transition.actor());
        entity.setReason(transition.reason());
        entity.setTransitionedAt(transition.transitionedAt());

        historyRepository.save(entity);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TransitionRecord> findByCaseId(String caseId) {

        return historyRepository
                .findByCaseEntity_CaseIdOrderByTransitionedAtAscHistoryIdAsc(caseId)
                .stream()
                .map(entity -> new TransitionRecord(
                        entity.getCaseEntity().getCaseId(),
                        entity.getFromState(),
                        entity.getToState(),
                        entity.getAction(),
                        entity.getActor(),
                        entity.getReason(),
                        entity.getTransitionedAt()
                ))
                .toList();
    }
}
