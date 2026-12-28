package com.reconiq.resolution.service;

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
import static org.mockito.Mockito.mock;

class CaseServiceTest {

    private InMemoryCasePersistencePort persistencePort;
    private CaseService caseService;

    @BeforeEach
    void setUp() {
        persistencePort = new InMemoryCasePersistencePort();

        caseService = new CaseService(
                persistencePort,
                mock(AnomalyScoringClient.class),
                "http://localhost:8000"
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
