package com.reconiq.reconciliation.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Events written at the same moment must still form one unbroken chain.
 * Runs on PostgreSQL because H2 does not lock the chain head reliably. Skipped when Docker is not running.
 */
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({AuditService.class, AuditVerifyService.class, AuditRecordSigner.class,
        AuditCheckpointStore.class, AuditTestCheckpoint.class})
@DirtiesContext // Closes the connections before the container stops.
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AuditChainConcurrencyTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static Path checkpointFolder;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        checkpointFolder = AuditTestCheckpoint.useNewFolder(registry);
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
    }

    @Autowired
    private AuditService auditService;

    @Autowired
    private AuditVerifyService verifyService;

    @Autowired
    private AuditTestCheckpoint checkpoint;

    @RepeatedTest(5)
    void simultaneousWritersProduceOneUnbrokenChain() throws Exception {
        checkpoint.startNewTrail(checkpointFolder);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<AuditRecord>> writers = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                String details = "caseId=" + i;
                writers.add(() -> auditService.recordSystemEvent("asha", "REVIEWER", "APPROVE", "test", details));
            }
            for (Future<AuditRecord> written : pool.invokeAll(writers)) {
                written.get();
            }
        } finally {
            pool.shutdownNow();
        }

        AuditVerifyResponse result = verifyService.verifyAll();
        assertTrue(result.passed(), () -> "problem: " + result.problem());
        assertEquals(40, result.checked());
        assertEquals(40L, result.chainLength());
        assertEquals(40L, result.checkpointSequence());
    }
}
