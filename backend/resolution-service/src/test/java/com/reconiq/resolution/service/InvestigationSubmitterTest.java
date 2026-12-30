package com.reconiq.resolution.service;

import com.reconiq.resolution.port.CasePersistencePort;
import com.reconiq.resolution.port.CaseSnapshot;
import com.reconiq.resolution.port.CaseState;
import com.reconiq.resolution.port.InvestigationRequest;
import com.reconiq.resolution.port.InvestigationRequestPort;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** Against the real table and a stand-in for Phase 4. The sweep is run by hand, so the timer is set far away. */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.datasource.url=jdbc:postgresql://localhost:5432/reconiq_db",
        "spring.datasource.username=reconiq_user",
        "spring.datasource.password=reconiq_password",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "spring.flyway.schemas=resolution",
        "spring.flyway.default-schema=resolution",
        "reconiq.investigation-service.retry-interval-ms=3600000"
})
class InvestigationSubmitterTest {

    @Autowired
    private InvestigationRequestPort requests;

    @Autowired
    private CasePersistencePort cases;

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final TaskScheduler scheduler = mock(TaskScheduler.class);
    private final List<String> received = new CopyOnWriteArrayList<>();
    private volatile int answer = 202;
    private HttpServer phase4;
    private int port;

    @BeforeEach
    void startPhase4() throws Exception {
        clearCases();
        phase4 = listen(0);
        port = phase4.getAddress().getPort();
    }

    @AfterEach
    void stopPhase4() {
        phase4.stop(0);
        clearCases();
    }

    @Test
    void aCaseCreatedWhilePhase4IsDownIsSentOnceItIsBack() throws Exception {
        InvestigationSubmitter submitter = submitter();
        phase4.stop(0);
        String caseId = createCase(submitter, CaseState.OPEN);

        submitter.sendUnsent();
        assertThat(unsent()).containsExactly(caseId);

        phase4 = listen(port);
        submitter.sendUnsent();
        assertThat(received).singleElement().asString()
                .contains(caseId, "\"source_phase\":\"PHASE_3\"", "\"transaction_ids\":[\"evt-1\",\"evt-2\"]", "75.00");
        assertThat(unsent()).isEmpty();

        submitter.sendUnsent();
        assertThat(received).hasSize(1);
    }

    @Test
    void anErrorFromPhase4KeepsTheCaseAndDoesNotHoldUpTheOthers() {
        InvestigationSubmitter submitter = submitter();
        String first = createCase(submitter, CaseState.OPEN);
        String second = createCase(submitter, CaseState.OPEN);

        answer = 500;
        submitter.sendUnsent();

        assertThat(received).hasSize(2);
        assertThat(unsent()).containsExactlyInAnyOrder(first, second);
    }

    @Test
    void aCasePhase4AlreadyHasIsNotSentAgain() {
        InvestigationSubmitter submitter = submitter();
        createCase(submitter, CaseState.OPEN);

        answer = 409;
        submitter.sendUnsent();

        assertThat(unsent()).isEmpty();
    }

    @Test
    void aCaseThatNoLongerWaitsForAnInvestigationIsNotSent() {
        createCase(submitter(), CaseState.PENDING_REVIEW);

        assertThat(unsent()).isEmpty();
    }

    @Test
    void aReopenedCaseIsSentAgainWithItsCurrentDetailsAndAHigherCount() {
        InvestigationSubmitter submitter = submitter();
        String caseId = createCase(submitter, CaseState.OPEN);
        submitter.sendUnsent();
        InvestigationRequest first = requests.findByCaseId(caseId).orElseThrow();

        CaseSnapshot reopened = new CaseSnapshot(
                caseId, CaseState.INVESTIGATING, List.of("evt-1", "evt-3"), new BigDecimal("80.10"), BigDecimal.ONE);
        transactions.executeWithoutResult(status -> submitter.resubmit(cases.save(reopened)));

        // An answer to the first request that arrives late does not count for the new one.
        requests.markSent(first);
        assertThat(unsent()).containsExactly(caseId);

        submitter.sendUnsent();
        assertThat(received).hasSize(2);
        assertThat(received.get(0)).contains("\"reopen_count\":0");
        assertThat(received.get(1)).contains("\"reopen_count\":1", "\"source_phase\":\"PHASE_3\"",
                "\"transaction_ids\":[\"evt-1\",\"evt-3\"]", "80.10", "\"pattern_score\":2");
        assertThat(unsent()).isEmpty();
    }

    @Test
    void nothingIsSavedOrSentWhenCreatingTheCaseFails() {
        InvestigationSubmitter submitter = submitter();

        transactions.executeWithoutResult(status -> {
            createCase(submitter, CaseState.OPEN);
            status.setRollbackOnly();
        });

        assertThat(unsent()).isEmpty();
        verify(scheduler, never()).schedule(any(Runnable.class), any(java.time.Instant.class));
    }

    private InvestigationSubmitter submitter() {
        return new InvestigationSubmitter(requests, scheduler, "http://127.0.0.1:" + port);
    }

    private String createCase(InvestigationSubmitter submitter, CaseState state) {
        String caseId = "SUBMIT-" + UUID.randomUUID();
        transactions.executeWithoutResult(status -> {
            cases.save(new CaseSnapshot(
                    caseId, state, List.of("evt-1", "evt-2"), new BigDecimal("75.00"), BigDecimal.ZERO));
            submitter.submit(new InvestigationRequest(caseId, "PHASE_3", List.of("evt-1", "evt-2"),
                    Map.of("discrepancy_amount", new BigDecimal("75.00"), "pattern_score", 2), 0));
        });
        return caseId;
    }

    private List<String> unsent() {
        return requests.findUnsent(50).stream().map(InvestigationRequest::caseId).toList();
    }

    private void clearCases() {
        jdbcTemplate.update("DELETE FROM resolution.cases WHERE case_id LIKE 'SUBMIT-%'");
    }

    private HttpServer listen(int onPort) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", onPort), 0);
        server.createContext("/investigate", exchange -> {
            received.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = "{\"status\":\"accepted\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(answer, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        return server;
    }
}
