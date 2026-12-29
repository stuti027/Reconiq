package com.reconiq.resolution.persistence.adapter;

import com.reconiq.resolution.port.CasePersistencePort;
import com.reconiq.resolution.port.CaseSnapshot;
import com.reconiq.resolution.port.CaseState;
import com.reconiq.resolution.port.ResolutionAction;
import com.reconiq.resolution.port.ResolutionHistoryPort;
import com.reconiq.resolution.port.TransitionRecord;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.datasource.url=jdbc:postgresql://localhost:5432/reconiq_db",
        "spring.datasource.username=reconiq_user",
        "spring.datasource.password=reconiq_password",
        "spring.datasource.driver-class-name=org.postgresql.Driver",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.open-in-view=false",
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration",
        "spring.flyway.schemas=resolution",
        "spring.flyway.default-schema=resolution"
})
@Transactional
class JpaResolutionHistoryAdapterTest {

    @Autowired
    private CasePersistencePort casePersistencePort;

    @Autowired
    private ResolutionHistoryPort resolutionHistoryPort;

    @Autowired
    private EntityManager entityManager;

    @Test
    void recordTransitionShouldPersistWorkflowHistory() {
        String caseId = uniqueCaseId();

        saveTestCase(caseId);

        Instant transitionTime = Instant.parse("2026-12-17T10:00:00Z");

        TransitionRecord transition = new TransitionRecord(
                caseId,
                CaseState.OPEN,
                CaseState.INVESTIGATING,
                ResolutionAction.MANUAL_ESCALATION,
                "test-actor",
                "Investigation started",
                transitionTime
        );

        resolutionHistoryPort.recordTransition(transition);

        entityManager.flush();
        entityManager.clear();

        List<TransitionRecord> history =
                resolutionHistoryPort.findByCaseId(caseId);

        assertEquals(1, history.size());

        TransitionRecord saved = history.get(0);

        assertEquals(caseId, saved.caseId());
        assertEquals(CaseState.OPEN, saved.fromState());
        assertEquals(CaseState.INVESTIGATING, saved.toState());
        assertEquals(ResolutionAction.MANUAL_ESCALATION, saved.action());
        assertEquals("test-actor", saved.actor());
        assertEquals("Investigation started", saved.reason());
        assertEquals(transitionTime, saved.transitionedAt());
    }

    @Test
    void findByCaseIdShouldReturnHistoryInChronologicalOrder() {
        String caseId = uniqueCaseId();

        saveTestCase(caseId);

        Instant firstTime = Instant.parse("2026-12-17T10:00:00Z");
        Instant secondTime = Instant.parse("2026-12-17T10:05:00Z");
        Instant thirdTime = Instant.parse("2026-12-17T10:10:00Z");

        resolutionHistoryPort.recordTransition(new TransitionRecord(
                caseId,
                CaseState.OPEN,
                CaseState.INVESTIGATING,
                ResolutionAction.MANUAL_ESCALATION,
                "actor-1",
                "Investigation started",
                firstTime
        ));

        resolutionHistoryPort.recordTransition(new TransitionRecord(
                caseId,
                CaseState.INVESTIGATING,
                CaseState.PENDING_REVIEW,
                ResolutionAction.MANUAL_ESCALATION,
                "actor-2",
                "Review requested",
                secondTime
        ));

        resolutionHistoryPort.recordTransition(new TransitionRecord(
                caseId,
                CaseState.PENDING_REVIEW,
                CaseState.APPROVED,
                ResolutionAction.LEDGER_ADJUSTMENT,
                "actor-3",
                "Adjustment approved",
                thirdTime
        ));

        entityManager.flush();
        entityManager.clear();

        List<TransitionRecord> history =
                resolutionHistoryPort.findByCaseId(caseId);

        assertEquals(3, history.size());

        assertEquals(CaseState.INVESTIGATING, history.get(0).toState());
        assertEquals(CaseState.PENDING_REVIEW, history.get(1).toState());
        assertEquals(CaseState.APPROVED, history.get(2).toState());

        assertEquals(firstTime, history.get(0).transitionedAt());
        assertEquals(secondTime, history.get(1).transitionedAt());
        assertEquals(thirdTime, history.get(2).transitionedAt());
    }

    private void saveTestCase(String caseId) {
        casePersistencePort.save(new CaseSnapshot(
                caseId,
                CaseState.OPEN,
                List.of("EVENT-001"),
                new BigDecimal("100.00"),
                new BigDecimal("0.500000")
        ));
    }

    private String uniqueCaseId() {
        return "HISTORY-TEST-" + UUID.randomUUID();
    }
}
