
package com.reconciliation.consumer;

import com.reconciliation.model.CanonicalTransactionRecord;
import com.reconciliation.model.MatchingResult;
import com.reconciliation.model.MatchingState;
import com.reconciliation.repository.MatchResultRepository;
import com.reconciliation.repository.PendingReconciliationRepository;
import com.reconciliation.service.CanonicalTransactionMapper;
import com.reconciliation.service.MatchingStateService;
import com.reconciliation.service.ReconciliationProcessor;

import org.apache.avro.generic.GenericRecord;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

@Component
public class CanonicalTransactionConsumer {

    private static final Logger log =
            LoggerFactory.getLogger(CanonicalTransactionConsumer.class);

    private final CanonicalTransactionMapper mapper;
    private final MatchingStateService matchingStateService;
    private final ReconciliationProcessor reconciliationProcessor;
    private final MatchResultRepository matchResultRepository;
    private final PendingReconciliationRepository pendingRepository;
    private final Duration pendingWaitingPeriod;

    public CanonicalTransactionConsumer(
            MatchingStateService matchingStateService,
            MatchResultRepository matchResultRepository,
            PendingReconciliationRepository pendingRepository,
            @Value("${reconciliation.pending.wait-seconds:180}")
            long pendingWaitingSeconds) {

        this.mapper = new CanonicalTransactionMapper();
        this.matchingStateService = matchingStateService;
        this.matchResultRepository = matchResultRepository;
        this.pendingRepository = pendingRepository;
        this.reconciliationProcessor = new ReconciliationProcessor();

        this.pendingWaitingPeriod = Duration.ofSeconds(
                Math.max(0, pendingWaitingSeconds)
        );
    }

    @KafkaListener(
            topics = "${reconciliation.kafka.topic:txn.canonical}",
            groupId = "${spring.kafka.consumer.group-id:reconciliation-service}"
    )
    public void consume(
            ConsumerRecord<String, GenericRecord> record) {

        if (record == null || record.value() == null) {
            log.warn("Ignoring empty canonical transaction record");
            return;
        }

        CanonicalTransactionRecord transaction =
                mapper.map(record.value());

        if (transaction == null) {
            log.warn("Ignoring canonical record that could not be mapped");
            return;
        }

        if (transaction.getEventId() == null
                || transaction.getEventId().isBlank()) {
            log.warn("Ignoring transaction without an event ID");
            return;
        }

        matchingStateService.addTransaction(transaction);

        pendingRepository.register(
                transaction,
                pendingWaitingPeriod
        );

        MatchingState state =
                matchingStateService.getState();

        List<MatchingResult> results =
                reconciliationProcessor.process(
                        transaction,
                        state
                );

        if (results == null || results.isEmpty()) {
            log.info(
                    "Transaction {} is awaiting reconciliation candidates",
                    transaction.getEventId()
            );
            return;
        }

        boolean hasSuccessfulResult = results.stream()
                .anyMatch(this::isSuccessful);

        if (hasSuccessfulResult) {

            matchResultRepository.saveResults(
                    results,
                    transaction,
                    state
            );

            matchingStateService.persistReconciled(state);

            pendingRepository.markFinalized(
                    transaction.getEventId(),
                    false
            );

            log.info(
                    "Transaction {} reconciled successfully",
                    transaction.getEventId()
            );

            return;
        }

        boolean hasUnmatchedResult = results.stream()
                .anyMatch(result ->
                        result != null
                                && "UNMATCHED".equals(result.getStatus())
                );

        if (hasUnmatchedResult) {
            log.info(
                    "Transaction {} is provisionally unmatched. " +
                    "It will be rechecked after {} seconds.",
                    transaction.getEventId(),
                    pendingWaitingPeriod.toSeconds()
            );
            return;
        }

        log.warn(
                "Transaction {} produced no final reconciliation result. " +
                "It remains pending.",
                transaction.getEventId()
        );
    }

    private boolean isSuccessful(MatchingResult result) {

        if (result == null) {
            return false;
        }

        return "MATCHED".equals(result.getStatus())
                || "MATCHED_WITH_DIFFERENCE".equals(result.getStatus())
                || "DUPLICATE".equals(result.getStatus());
    }
}
