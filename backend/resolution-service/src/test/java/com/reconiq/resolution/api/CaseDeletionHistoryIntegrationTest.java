package com.reconiq.resolution.api;

import com.reconiq.resolution.port.CasePersistencePort;
import com.reconiq.resolution.port.CaseSnapshot;
import com.reconiq.resolution.port.CaseState;
import com.reconiq.resolution.port.ResolutionHistoryPort;
import com.reconiq.resolution.port.TransitionRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
@AutoConfigureMockMvc
class CaseDeletionHistoryIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CasePersistencePort casePersistencePort;

    @Autowired
    private ResolutionHistoryPort resolutionHistoryPort;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void shouldRejectCaseDeletionWhenWorkflowHistoryExists() throws Exception {

        String caseId = "DELETE-HISTORY-TEST-" + UUID.randomUUID();

        CaseSnapshot snapshot = new CaseSnapshot(
                caseId,
                CaseState.OPEN,
                List.of("event-delete-test"),
                new BigDecimal("75.00"),
                new BigDecimal("0.65")
        );

        casePersistencePort.save(snapshot);

        resolutionHistoryPort.recordTransition(
                new TransitionRecord(
                        caseId,
                        null,
                        CaseState.OPEN,
                        null,
                        "test-actor",
                        "Initial case creation",
                        Instant.now()
                )
        );

        try {
            mockMvc.perform(delete("/api/v1/cases/{caseId}", caseId))
                    .andExpect(status().isConflict());

            CaseSnapshot persistedCase =
                    casePersistencePort.findById(caseId).orElseThrow();

            assertEquals(CaseState.OPEN, persistedCase.state());

            assertEquals(
                    1,
                    resolutionHistoryPort.findByCaseId(caseId).size(),
                    "Workflow history must remain intact"
            );

        } finally {
            // Remove history first because the foreign key restricts deletion.
            jdbcTemplate.update(
                    "DELETE FROM resolution.workflow_history WHERE case_id = ?",
                    caseId
            );

            casePersistencePort.deleteById(caseId);
        }
    }
}
