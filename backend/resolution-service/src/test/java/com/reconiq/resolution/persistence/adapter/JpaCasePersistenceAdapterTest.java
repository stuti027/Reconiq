package com.reconiq.resolution.persistence.adapter;

import com.reconiq.resolution.port.CasePersistencePort;
import com.reconiq.resolution.port.CaseSnapshot;
import com.reconiq.resolution.port.CaseState;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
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
class JpaCasePersistenceAdapterTest {

    @Autowired
    private CasePersistencePort casePersistencePort;

    @Autowired
    private EntityManager entityManager;

    @Test
    void saveShouldPersistCaseAndTransactionIds() {
        String caseId = uniqueCaseId();

        CaseSnapshot snapshot = new CaseSnapshot(
                caseId,
                CaseState.OPEN,
                List.of("EVENT-001", "EVENT-002"),
                new BigDecimal("150.00"),
                new BigDecimal("0.850000")
        );

        casePersistencePort.save(snapshot);

        entityManager.flush();
        entityManager.clear();

        CaseSnapshot retrieved = casePersistencePort.findById(caseId)
                .orElseThrow();

        assertEquals(caseId, retrieved.caseId());
        assertEquals(CaseState.OPEN, retrieved.state());
        assertEquals(
                List.of("EVENT-001", "EVENT-002"),
                retrieved.transactionIds()
        );
        assertEquals(
                new BigDecimal("150.00"),
                retrieved.discrepancyAmount()
        );
        assertEquals(
                new BigDecimal("0.850000"),
                retrieved.anomalyScore()
        );
    }

    @Test
    void findAllShouldReturnPersistedCase() {
        String caseId = uniqueCaseId();

        CaseSnapshot snapshot = new CaseSnapshot(
                caseId,
                CaseState.INVESTIGATING,
                List.of("EVENT-003"),
                new BigDecimal("250.00"),
                new BigDecimal("0.700000")
        );

        casePersistencePort.save(snapshot);
        entityManager.flush();
        entityManager.clear();

        List<CaseSnapshot> cases = casePersistencePort.findAll();

        assertTrue(cases.stream()
                .anyMatch(c -> c.caseId().equals(caseId)));
    }

    @Test
    void deleteShouldRemoveCaseAndItsTransactionIds() {
        String caseId = uniqueCaseId();

        CaseSnapshot snapshot = new CaseSnapshot(
                caseId,
                CaseState.OPEN,
                List.of("EVENT-004", "EVENT-005"),
                new BigDecimal("100.00"),
                new BigDecimal("0.500000")
        );

        casePersistencePort.save(snapshot);
        entityManager.flush();

        casePersistencePort.deleteById(caseId);
        entityManager.flush();
        entityManager.clear();

        assertTrue(casePersistencePort.findById(caseId).isEmpty());
    }

    private String uniqueCaseId() {
        return "JPA-TEST-" + UUID.randomUUID();
    }
}
