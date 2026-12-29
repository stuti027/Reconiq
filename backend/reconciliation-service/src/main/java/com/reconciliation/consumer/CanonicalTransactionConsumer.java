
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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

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
                    "Transaction {} is awaiting additional settlement candidates",
                    transaction.getEventId()
            );
            return;
        }

        List<MatchingResult> successfulResults = results.stream()
                .filter(this::isSuccessful)
                .toList();

        if (!successfulResults.isEmpty()) {

            matchResultRepository.saveResults(
                    successfulResults,
                    transaction,
                    state
            );

            matchingStateService.persistReconciled(state);

            Set<String> matchedEventIds =
                    resolveMatchedEventIds(
                            successfulResults,
                            transaction,
                            state
                    );

            pendingRepository.markFinalizedForEvents(
                    matchedEventIds,
                    false
            );

            log.info(
                    "Transaction {} reconciled successfully with {} participant event(s)",
                    transaction.getEventId(),
                    matchedEventIds.size()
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

    private Set<String> resolveMatchedEventIds(
            List<MatchingResult> results,
            CanonicalTransactionRecord currentTransaction,
            MatchingState state) {

        Set<String> eventIds = new HashSet<>();

        if (currentTransaction != null
                && currentTransaction.getEventId() != null) {
            eventIds.add(currentTransaction.getEventId());
        }

        for (MatchingResult result : results) {

            if (result == null) {
                continue;
            }

            if ("DUPLICATE".equals(result.getStatus())) {
                addDuplicateEventIds(
                        result,
                        currentTransaction,
                        state,
                        eventIds
                );
                continue;
            }

            List<String> gatewayIds =
                    splitTransactionIds(
                            result.getGatewayTransactionId());

            List<String> bankIds =
                    splitTransactionIds(
                            result.getBankTransactionId());

            addEventsForTransactionIds(
                    state.getGatewayTransactions(),
                    gatewayIds,
                    eventIds
            );

            addEventsForTransactionIds(
                    state.getBankTransactions(),
                    bankIds,
                    eventIds
            );
        }

        return eventIds;
    }

    private void addDuplicateEventIds(
            MatchingResult result,
            CanonicalTransactionRecord currentTransaction,
            MatchingState state,
            Set<String> eventIds) {

        if (currentTransaction == null) {
            return;
        }

        String existingTransactionId =
                result.getBankTransactionId();

        if (existingTransactionId == null
                || existingTransactionId.isBlank()) {
            return;
        }

        List<CanonicalTransactionRecord> sameSourceTransactions;

        if ("PAYMENT_GATEWAY".equals(currentTransaction.getSource())) {
            sameSourceTransactions = state.getGatewayTransactions();
        } else if ("BANK".equals(currentTransaction.getSource())) {
            sameSourceTransactions = state.getBankTransactions();
        } else {
            return;
        }

        for (CanonicalTransactionRecord existing :
                sameSourceTransactions) {

            if (existing != null
                    && existing.getEventId() != null
                    && existing.getTransactionId() != null
                    && existingTransactionId.equals(
                            existing.getTransactionId())) {
                eventIds.add(existing.getEventId());
            }
        }
    }

    private void addEventsForTransactionIds(
            List<CanonicalTransactionRecord> transactions,
            List<String> transactionIds,
            Set<String> eventIds) {

        if (transactions == null || transactionIds.isEmpty()) {
            return;
        }

        for (CanonicalTransactionRecord transaction : transactions) {

            if (transaction == null
                    || transaction.getEventId() == null
                    || transaction.getTransactionId() == null) {
                continue;
            }

            if (transactionIds.contains(
                    transaction.getTransactionId())) {
                eventIds.add(transaction.getEventId());
            }
        }
    }

    private List<String> splitTransactionIds(String transactionIds) {

        if (transactionIds == null || transactionIds.isBlank()) {
            return List.of();
        }

        return java.util.Arrays.stream(transactionIds.split(","))
                .map(String::trim)
                .filter(id -> !id.isEmpty())
                .toList();
    }

    private boolean isSuccessful(MatchingResult result) {

        return result != null
                && ("MATCHED".equals(result.getStatus())
                || "MATCHED_WITH_DIFFERENCE".equals(
                        result.getStatus())
                || "DUPLICATE".equals(result.getStatus()));
    }
}
