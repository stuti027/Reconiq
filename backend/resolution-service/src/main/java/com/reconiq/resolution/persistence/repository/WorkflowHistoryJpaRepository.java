package com.reconiq.resolution.persistence.repository;

import com.reconiq.resolution.persistence.entity.WorkflowHistoryEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface WorkflowHistoryJpaRepository
        extends JpaRepository<WorkflowHistoryEntity, Long> {

    List<WorkflowHistoryEntity>
    findByCaseEntity_CaseIdOrderByTransitionedAtAscHistoryIdAsc(String caseId);
}
