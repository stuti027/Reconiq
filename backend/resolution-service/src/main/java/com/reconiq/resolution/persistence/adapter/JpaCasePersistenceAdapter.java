package com.reconiq.resolution.persistence.adapter;

import com.reconiq.resolution.persistence.entity.CaseEntity;
import com.reconiq.resolution.persistence.entity.CaseTransactionIdEntity;
import com.reconiq.resolution.persistence.repository.CaseJpaRepository;
import com.reconiq.resolution.port.CasePersistencePort;
import com.reconiq.resolution.port.CaseSnapshot;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
@ConditionalOnProperty(name = "spring.datasource.url")
public class JpaCasePersistenceAdapter implements CasePersistencePort {

    private final CaseJpaRepository caseRepository;

    public JpaCasePersistenceAdapter(CaseJpaRepository caseRepository) {
        this.caseRepository = caseRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CaseSnapshot> findById(String caseId) {
        return caseRepository.findById(caseId)
                .map(this::toSnapshot);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CaseSnapshot> findAll() {
        return caseRepository.findAll()
                .stream()
                .map(this::toSnapshot)
                .toList();
    }

    @Override
    @Transactional
    public CaseSnapshot save(CaseSnapshot snapshot) {

        CaseEntity entity = caseRepository.findById(snapshot.caseId())
                .orElseGet(CaseEntity::new);

        entity.setCaseId(snapshot.caseId());
        entity.setState(snapshot.state());
        entity.setDiscrepancyAmount(snapshot.discrepancyAmount());
        entity.setAnomalyScore(snapshot.anomalyScore());

        List<CaseTransactionIdEntity> transactionEntities =
                new ArrayList<>();

        for (int i = 0; i < snapshot.transactionIds().size(); i++) {
            transactionEntities.add(
                    new CaseTransactionIdEntity(
                            i,
                            snapshot.transactionIds().get(i)
                    )
            );
        }

        entity.setTransactionIds(transactionEntities);

        CaseEntity saved = caseRepository.save(entity);

        return toSnapshot(saved);
    }

    @Override
    @Transactional
    public void deleteById(String caseId) {
        caseRepository.deleteById(caseId);
    }

    private CaseSnapshot toSnapshot(CaseEntity entity) {

        List<String> transactionIds = entity.getTransactionIds()
                .stream()
                .map(CaseTransactionIdEntity::getTransactionId)
                .toList();

        return new CaseSnapshot(
                entity.getCaseId(),
                entity.getState(),
                transactionIds,
                entity.getDiscrepancyAmount(),
                entity.getAnomalyScore()
        );
    }
}
