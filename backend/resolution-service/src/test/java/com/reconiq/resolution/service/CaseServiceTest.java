package com.reconiq.resolution.service;

import com.reconiq.resolution.api.dto.AnomalyFeatures;
import com.reconiq.resolution.api.dto.CreateCaseRequest;
import com.reconiq.resolution.api.dto.UpdateCaseRequest;
import com.reconiq.resolution.port.CasePersistencePort;
import com.reconiq.resolution.port.CaseSnapshot;
import com.reconiq.resolution.port.CaseState;
import com.reconiq.resolution.workflow.CaseNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CaseServiceTest {

    private InMemoryCasePersistencePort persistencePort;
    private AnomalyScoringClient anomalyScoringClient;
    private InvestigationSubmitter investigationSubmitter;
    private CaseService caseService;

    @BeforeEach
    void setUp() {
        persistencePort = new InMemoryCasePersistencePort();

        anomalyScoringClient = mock(AnomalyScoringClient.class);

        investigationSubmitter = mock(InvestigationSubmitter.class);

        caseService = new CaseService(
                persistencePort,
                anomalyScoringClient,
                investigationSubmitter
        );
    }

    @Test
    void createCaseShouldCreateCaseInOpenState() {
        CreateCaseRequest request = createRequest("CASE-001");

        CaseSnapshot result = caseService.createCase(request);

        assertEquals("CASE-001", result.caseId());
        assertEquals(CaseState.OPEN, result.state());
        assertEquals(List.of("EVENT-001", "EVENT-002"), result.transactionIds());
        assertEquals(new BigDecimal("150.00"), result.discrepancyAmount());
        assertEquals(new BigDecimal("0.85"), result.anomalyScore());
        verify(investigationSubmitter).submit(argThat(sent ->
                sent.caseId().equals("CASE-001")
                        && sent.sourcePhase().equals("PHASE_6")
                        && sent.transactionIds().equals(List.of("EVENT-001", "EVENT-002"))
                        && sent.context().get("anomaly_score").equals(new BigDecimal("0.85"))));
    }

    @Test
    void createCaseShouldRequireReviewWhenScoringFails() {
        when(anomalyScoringClient.scoreAndPersist(FEATURES))
                .thenReturn(Optional.empty());

        CaseSnapshot result = caseService.createCase(
                createScoredRequest("CASE-001", null));

        assertEquals(0, BigDecimal.ONE.compareTo(result.anomalyScore()));
        assertEquals(result, persistencePort.findById("CASE-001").orElseThrow());
    }

    @Test
    void createCaseShouldNotTrustSuppliedScoreWhenScoringFails() {
        when(anomalyScoringClient.scoreAndPersist(FEATURES))
                .thenReturn(Optional.empty());

        CaseSnapshot result = caseService.createCase(
                createScoredRequest("CASE-001", new BigDecimal("0.10")));

        assertEquals(0, BigDecimal.ONE.compareTo(result.anomalyScore()));
    }

    @Test
    void createCaseShouldUseReturnedScoreWhenScoringSucceeds() {
        when(anomalyScoringClient.scoreAndPersist(FEATURES))
                .thenReturn(Optional.of(new AnomalyScoringClient.AnomalyResult(
                        new BigDecimal("0.20"), false, BigDecimal.ZERO,
                        List.of(), "ISOLATION_FOREST+DBSCAN", "v1")));

        CaseSnapshot result = caseService.createCase(
                createScoredRequest("CASE-001", null));

        assertEquals(new BigDecimal("0.20"), result.anomalyScore());
    }

    @Test
    void createCaseShouldNotCallScoringWithoutFeatures() {
        CaseSnapshot result = caseService.createCase(createRequest("CASE-001"));

        assertEquals(new BigDecimal("0.85"), result.anomalyScore());
        verifyNoInteractions(anomalyScoringClient);
    }

    @Test
    void createCaseShouldRejectDuplicateCaseId() {
        caseService.createCase(createRequest("CASE-001"));

        assertThrows(
                CaseAlreadyExistsException.class,
                () -> caseService.createCase(createRequest("CASE-001"))
        );
    }

    @Test
    void getCaseShouldReturnExistingCase() {
        caseService.createCase(createRequest("CASE-001"));

        CaseSnapshot result = caseService.getCase("CASE-001");

        assertEquals("CASE-001", result.caseId());
    }

    @Test
    void getCaseShouldThrowWhenCaseDoesNotExist() {
        assertThrows(
                CaseNotFoundException.class,
                () -> caseService.getCase("UNKNOWN-CASE")
        );
    }

    @Test
    void updateCaseShouldUpdateDetailsAndPreserveState() {
        CaseSnapshot existing = new CaseSnapshot(
                "CASE-001",
                CaseState.INVESTIGATING,
                List.of("EVENT-001"),
                new BigDecimal("100.00"),
                new BigDecimal("0.50")
        );
        persistencePort.save(existing);

        UpdateCaseRequest request = new UpdateCaseRequest(
                List.of("EVENT-003", "EVENT-004"),
                new BigDecimal("250.00"),
                new BigDecimal("0.90")
        );

        CaseSnapshot result = caseService.updateCase("CASE-001", request);

        assertEquals(CaseState.INVESTIGATING, result.state());
        assertEquals(List.of("EVENT-003", "EVENT-004"), result.transactionIds());
        assertEquals(new BigDecimal("250.00"), result.discrepancyAmount());
        assertEquals(new BigDecimal("0.90"), result.anomalyScore());
    }

    @Test
    void getAllCasesShouldReturnAllStoredCases() {
        caseService.createCase(createRequest("CASE-001"));
        caseService.createCase(createRequest("CASE-002"));

        List<CaseSnapshot> results = caseService.getAllCases();

        assertEquals(2, results.size());
        assertTrue(results.stream()
                .anyMatch(c -> c.caseId().equals("CASE-001")));
        assertTrue(results.stream()
                .anyMatch(c -> c.caseId().equals("CASE-002")));
    }

    @Test
    void deleteCaseShouldRemoveExistingCase() {
        caseService.createCase(createRequest("CASE-001"));

        caseService.deleteCase("CASE-001");

        assertTrue(persistencePort.findById("CASE-001").isEmpty());
    }

    @Test
    void deleteCaseShouldThrowWhenCaseDoesNotExist() {
        assertThrows(
                CaseNotFoundException.class,
                () -> caseService.deleteCase("UNKNOWN-CASE")
        );
    }

    private static final AnomalyFeatures FEATURES = new AnomalyFeatures(
            "EVENT-001", new BigDecimal("999999.00"), 50,
            new BigDecimal("9.0"), 50, 1, "TRANSFER");

    private CreateCaseRequest createScoredRequest(
            String caseId, BigDecimal suppliedScore) {
        return new CreateCaseRequest(
                caseId,
                List.of("EVENT-001", "EVENT-002"),
                BigDecimal.ZERO,
                suppliedScore,
                FEATURES
        );
    }

    private CreateCaseRequest createRequest(String caseId) {
        return new CreateCaseRequest(
                caseId,
                List.of("EVENT-001", "EVENT-002"),
                new BigDecimal("150.00"),
                new BigDecimal("0.85"),
                null
        );
    }

    private static class InMemoryCasePersistencePort
            implements CasePersistencePort {

        private final Map<String, CaseSnapshot> cases =
                new ConcurrentHashMap<>();

        @Override
        public Optional<CaseSnapshot> findById(String caseId) {
            return Optional.ofNullable(cases.get(caseId));
        }

        @Override
        public List<CaseSnapshot> findAll() {
            return List.copyOf(cases.values());
        }

        @Override
        public CaseSnapshot save(CaseSnapshot snapshot) {
            cases.put(snapshot.caseId(), snapshot);
            return snapshot;
        }

        @Override
        public void deleteById(String caseId) {
            cases.remove(caseId);
        }
    }
}
