package com.reconiq.resolution.service;

import com.reconiq.resolution.api.dto.CreateCaseRequest;
import com.reconiq.resolution.api.dto.UpdateCaseRequest;
import com.reconiq.resolution.port.CasePersistencePort;
import com.reconiq.resolution.port.CaseSnapshot;
import com.reconiq.resolution.port.CaseState;
import com.reconiq.resolution.workflow.CaseNotFoundException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.Objects;

@Service
@Transactional
public class CaseService {

    private final CasePersistencePort casePersistencePort;
    private final AnomalyScoringClient anomalyScoringClient;

    @Autowired
    public CaseService(
            CasePersistencePort casePersistencePort,
            AnomalyScoringClient anomalyScoringClient) {

        this.casePersistencePort =
                Objects.requireNonNull(casePersistencePort);

        this.anomalyScoringClient =
                Objects.requireNonNull(anomalyScoringClient);
    }

    public CaseSnapshot createCase(CreateCaseRequest request) {

        if (casePersistencePort.findById(request.caseId()).isPresent()) {
            throw new CaseAlreadyExistsException(request.caseId());
        }

        BigDecimal anomalyScore = request.anomalyScore() == null
                ? BigDecimal.ONE
                : request.anomalyScore();

        if (request.anomalyFeatures() != null) {

            String eventId = request.anomalyFeatures().eventId();

            if (!request.transactionIds().contains(eventId)) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Anomaly feature eventId must belong to the case transactionIds"
                );
            }

            anomalyScore = anomalyScoringClient
                    .scoreAndPersist(request.anomalyFeatures())
                    .orElse(BigDecimal.ONE);
        }

        CaseSnapshot snapshot = new CaseSnapshot(
                request.caseId(),
                CaseState.OPEN,
                request.transactionIds(),
                request.discrepancyAmount(),
                anomalyScore
        );

        try {
            return casePersistencePort.save(snapshot);
        } catch (DataIntegrityViolationException exception) {
            throw new CaseAlreadyExistsException(request.caseId());
        }
    }

    @Transactional(readOnly = true)
    public CaseSnapshot getCase(String caseId) {
        return casePersistencePort.findById(caseId)
                .orElseThrow(() -> new CaseNotFoundException(caseId));
    }

    public CaseSnapshot updateCase(
            String caseId,
            UpdateCaseRequest request) {

        CaseSnapshot existing = getCase(caseId);

        CaseSnapshot updated = new CaseSnapshot(
                existing.caseId(),
                existing.state(),
                request.transactionIds(),
                request.discrepancyAmount(),
                request.anomalyScore()
        );

        return casePersistencePort.save(updated);
    }

    @Transactional(readOnly = true)
    public java.util.List<CaseSnapshot> getAllCases() {
        return casePersistencePort.findAll();
    }

    public void deleteCase(String caseId) {
        getCase(caseId);
        casePersistencePort.deleteById(caseId);
    }
}
