package com.reconiq.resolution.persistence.repository;

import com.reconiq.resolution.persistence.entity.CaseEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CaseJpaRepository extends JpaRepository<CaseEntity, String> {
}
