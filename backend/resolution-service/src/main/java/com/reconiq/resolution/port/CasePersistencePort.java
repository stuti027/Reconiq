package com.reconiq.resolution.port;

import java.util.List;
import java.util.Optional;

public interface CasePersistencePort {

    Optional<CaseSnapshot> findById(String caseId);

    List<CaseSnapshot> findAll();

    CaseSnapshot save(CaseSnapshot snapshot);

    void deleteById(String caseId);
}
