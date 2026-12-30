package com.reconiq.resolution.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.reconiq.resolution.port.CaseSnapshot;
import com.reconiq.resolution.port.InvestigationRequest;
import com.reconiq.resolution.port.InvestigationRequestPort;
import com.reconiq.resolution.workflow.WorkflowValidationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Sends saved investigation requests to Phase 4, and sends them again until Phase 4 accepts them. Sending one twice is
 * harmless: Phase 4 answers that it already has it.
 */
@Component
public class InvestigationSubmitter {

    private static final Logger log = LoggerFactory.getLogger(InvestigationSubmitter.class);

    private static final int BATCH_SIZE = 50;

    private final InvestigationRequestPort requests;
    private final TaskScheduler scheduler;
    private final RestClient restClient;

    public InvestigationSubmitter(
            InvestigationRequestPort requests,
            TaskScheduler scheduler,
            @Value("${reconiq.investigation-service.url:http://localhost:8000}") String serviceUrl) {
        this.requests = Objects.requireNonNull(requests);
        this.scheduler = Objects.requireNonNull(scheduler);

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(2));
        requestFactory.setReadTimeout(Duration.ofSeconds(10));
        this.restClient = RestClient.builder().baseUrl(serviceUrl).requestFactory(requestFactory).build();
    }

    /** Saves the request with the caller's transaction and sends it in the background once that has committed. */
    public void submit(InvestigationRequest request) {
        requests.save(request);
        sendAfterCommit();
    }

    /** Asks Phase 4 to investigate a reopened case again, with the case's current IDs, amount and score. */
    public void resubmit(CaseSnapshot reopened) {
        InvestigationRequest previous = requests.findByCaseId(reopened.caseId())
                .orElseThrow(() -> new WorkflowValidationException(
                        "Case " + reopened.caseId() + " has no investigation request to repeat"));
        Map<String, Object> context = new HashMap<>(previous.context());
        context.put("transaction_ids", reopened.transactionIds());
        context.put("discrepancy_amount", reopened.discrepancyAmount());
        context.put("anomaly_score", reopened.anomalyScore());
        submit(new InvestigationRequest(
                reopened.caseId(),
                previous.sourcePhase(),
                reopened.transactionIds(),
                context,
                previous.reopenCount() + 1));
    }

    private void sendAfterCommit() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            scheduler.schedule(this::sendUnsent, Instant.now());
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                scheduler.schedule(InvestigationSubmitter.this::sendUnsent, Instant.now());
            }
        });
    }

    @Scheduled(
            initialDelayString = "${reconiq.investigation-service.retry-interval-ms:15000}",
            fixedDelayString = "${reconiq.investigation-service.retry-interval-ms:15000}")
    public void sendUnsent() {
        for (InvestigationRequest request : requests.findUnsent(BATCH_SIZE)) {
            try {
                send(request);
            } catch (RestClientResponseException exception) {
                log.error("Phase 4 refused case {} ({}); it will be sent again",
                        request.caseId(), exception.getStatusCode());
            } catch (RestClientException exception) {
                log.warn("Phase 4 could not be reached for case {}; unsent cases will be sent again: {}",
                        request.caseId(), exception.getMessage());
                return;
            }
        }
    }

    private void send(InvestigationRequest request) {
        try {
            InvestigationAck ack = restClient.post()
                    .uri("/investigate")
                    .body(request)
                    .retrieve()
                    .body(InvestigationAck.class);
            log.info("Phase 4 investigation submission for case {}: {}",
                    request.caseId(), ack == null ? "accepted without a status" : ack.status());
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode() != HttpStatus.CONFLICT) {
                throw exception;
            }
            // Phase 4 has this case with other content, so its result will come.
            log.warn("Phase 4 already has case {} with different content", request.caseId());
        }
        requests.markSent(request);
    }

    private record InvestigationAck(@JsonProperty("status") String status) {
    }
}
