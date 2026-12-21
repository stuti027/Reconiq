package com.reconiq.resolution.workflow;

import com.reconiq.resolution.port.CasePersistencePort;
import com.reconiq.resolution.port.CaseSnapshot;
import com.reconiq.resolution.port.CaseState;
import com.reconiq.resolution.port.ResolutionHistoryPort;
import com.reconiq.resolution.port.ResolutionAction;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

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
class StateTransitionRollbackIntegrationTest {

    @Autowired
    private CasePersistencePort casePersistencePort;

    @Autowired
    private StateTransitionEngine stateTransitionEngine;

    @MockBean
    private ResolutionHistoryPort resolutionHistoryPort;

    @Test
    void shouldRollbackCaseUpdateWhenHistoryPersistenceFails() {

        String caseId = "ROLLBACK-TEST-" + UUID.randomUUID();

        CaseSnapshot initialSnapshot = new CaseSnapshot(
                caseId,
                CaseState.OPEN,
                List.of("event-rollback-test"),
                new BigDecimal("75.00"),
                new BigDecimal("0.65")
        );

        casePersistencePort.save(initialSnapshot);

        doThrow(new RuntimeException("Simulated history persistence failure"))
                .when(resolutionHistoryPort)
                .recordTransition(any());

        WorkflowTransition transition = new WorkflowTransition(
                CaseState.INVESTIGATING,
                null,
                List.of(),
                "test-actor",
                "Testing transaction rollback",
                ResolutionAction.MANUAL_ESCALATION
        );

        assertThrows(
                RuntimeException.class,
                () -> stateTransitionEngine.transition(caseId, transition)
        );

        CaseSnapshot persistedSnapshot =
                casePersistencePort.findById(caseId).orElseThrow();

        assertEquals(
                CaseState.OPEN,
                persistedSnapshot.state(),
                "Case state should remain OPEN when history persistence fails"
        );

        assertEquals(
                initialSnapshot.transactionIds(),
                persistedSnapshot.transactionIds()
        );

        casePersistencePort.deleteById(caseId);
    }
}
