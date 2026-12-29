
package com.reconiq.resolution.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.reconiq.resolution.api.dto.AnomalyFeatures;
import com.reconiq.resolution.api.dto.CreateCaseRequest;
import com.reconiq.resolution.api.dto.UpdateCaseRequest;
import com.reconiq.resolution.port.CasePersistencePort;
import com.reconiq.resolution.port.CaseSnapshot;
import com.reconiq.resolution.port.CaseState;
import com.reconiq.resolution.workflow.CaseNotFoundException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
@Transactional
public class CaseService {

    private static final Logger log =
            LoggerFactory.getLogger(CaseService.class);

    private static final BigDecimal UNSCORED_ANOMALY_SCORE = BigDecimal.ONE;

    private final CasePersistencePort casePersistencePort;
    private final AnomalyScoringClient anomalyScoringClient;
    private final RestClient investigationClient;

    @Autowired
    public CaseService(
            CasePersistencePort casePersistencePort,
            AnomalyScoringClient anomalyScoringClient,
            @Value("${reconiq.investigation-service.url:http://localhost:8000}")
            String investigationServiceUrl) {

        this.casePersistencePort =
                Objects.requireNonNull(casePersistencePort);

        this.anomalyScoringClient =
                Objects.requireNonNull(anomalyScoringClient);

        this.investigationClient = RestClient.builder()
                .baseUrl(investigationServiceUrl)
                .build();
    }

    public CaseSnapshot createCase(CreateCaseRequest request) {

        if (request == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Case request cannot be null"
            );
        }

        if (casePersistencePort.findById(request.caseId()).isPresent()) {
            throw new CaseAlreadyExistsException(request.caseId());
        }

        BigDecimal anomalyScore = request.anomalyScore() == null
                ? BigDecimal.ZERO
                : request.anomalyScore();

        AnomalyScoringClient.AnomalyResult anomalyResult = null;

        if (request.anomalyFeatures() != null) {

            String eventId = request.anomalyFeatures().eventId();

            if (!request.transactionIds().contains(eventId)) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Anomaly feature eventId must belong to the case transactionIds"
                );
            }

            anomalyResult = anomalyScoringClient
                    .scoreAndPersist(request.anomalyFeatures())
                    .orElse(null);

            // Without a score the case must go to a reviewer, never auto-resolve.
            anomalyScore = anomalyResult == null
                    ? UNSCORED_ANOMALY_SCORE
                    : anomalyResult.anomalyScore();
        }

        CaseSnapshot snapshot = new CaseSnapshot(
                request.caseId(),
                CaseState.OPEN,
                request.transactionIds(),
                request.discrepancyAmount(),
                anomalyScore
        );

        CaseSnapshot saved;

        try {
            saved = casePersistencePort.save(snapshot);
        } catch (DataIntegrityViolationException exception) {
            throw new CaseAlreadyExistsException(request.caseId());
        }

        // Every newly created case goes to Phase 4.
        // Anomaly scoring is supplementary, not a prerequisite.
        submitForInvestigation(request, anomalyResult);

        return saved;
    }

    private void submitForInvestigation(
            CreateCaseRequest request,
            AnomalyScoringClient.AnomalyResult anomalyResult) {

        Map<String, Object> context = new HashMap<>();

        context.put(
                "discrepancy_amount",
                request.discrepancyAmount()
        );

        context.put(
                "source_phase",
                request.sourcePhase()
        );

        context.put(
                "anomaly_score",
                anomalyResult == null
                        ? request.anomalyScore()
                        : anomalyResult.anomalyScore()
        );

        context.put(
                "transaction_ids",
                request.transactionIds()
        );

        context.put(
                "anomaly_detected",
                anomalyResult != null && anomalyResult.isAnomaly()
        );

        if (anomalyResult != null) {
            context.put("pattern_score", anomalyResult.patternScore());
            context.put("pattern_codes", anomalyResult.patterns());
            context.put(
                    "detection_method",
                    anomalyResult.detectionMethod()
            );
            context.put("model_version", anomalyResult.modelVersion());
        }

        AnomalyFeatures features = request.anomalyFeatures();

        if (features != null) {

            Map<String, Object> featureContext = new HashMap<>();

            featureContext.put("event_id", features.eventId());
            featureContext.put("amount", features.amount());
            featureContext.put(
                    "velocity_10_steps",
                    features.velocity10Steps()
            );
            featureContext.put(
                    "amount_zscore_10_steps",
                    features.amountZscore10Steps()
            );
            featureContext.put(
                    "destination_velocity_10_steps",
                    features.destinationVelocity10Steps()
            );
            featureContext.put(
                    "destination_transaction_count",
                    features.destinationTransactionCount()
            );
            featureContext.put("type", features.type());

            context.put("features", featureContext);
        }

        InvestigationRequest investigationRequest =
                new InvestigationRequest(
                        request.caseId(),
                        request.sourcePhase(),
                        request.transactionIds(),
                        context
                );

        try {

            InvestigationAck response = investigationClient.post()
                    .uri("/investigate")
                    .body(investigationRequest)
                    .retrieve()
                    .body(InvestigationAck.class);

            if (response == null) {
                log.warn(
                        "Phase 4 returned an empty acknowledgement for case {}",
                        request.caseId()
                );
                return;
            }

            log.info(
                    "Phase 4 investigation submission for case {}: {}",
                    response.caseId(),
                    response.status()
            );

        } catch (RestClientException exception) {

            log.error(
                    "Failed to submit case {} to Phase 4: {}",
                    request.caseId(),
                    exception.getMessage()
            );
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
    public List<CaseSnapshot> getAllCases() {
        return casePersistencePort.findAll();
    }

    public void deleteCase(String caseId) {

        getCase(caseId);
        casePersistencePort.deleteById(caseId);
    }

    private record InvestigationRequest(

            @JsonProperty("case_id")
            String caseId,

            @JsonProperty("source_phase")
            String sourcePhase,

            @JsonProperty("transaction_ids")
            List<String> transactionIds,

            @JsonProperty("context")
            Map<String, Object> context
    ) {
    }

    private record InvestigationAck(

            @JsonProperty("case_id")
            String caseId,

            @JsonProperty("status")
            String status
    ) {
    }
}
