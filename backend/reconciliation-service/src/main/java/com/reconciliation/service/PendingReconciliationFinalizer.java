
package com.reconciliation.service;

import com.reconciliation.model.CanonicalTransactionRecord;
import com.reconciliation.model.MatchingResult;
import com.reconciliation.model.MatchingState;
import com.reconciliation.repository.MatchResultRepository;
import com.reconciliation.repository.PendingReconciliationRepository;
import com.reconciliation.repository.PendingReconciliationRepository.PendingReconciliation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
public class PendingReconciliationFinalizer {

    private static final Logger log =
            LoggerFactory.getLogger(PendingReconciliationFinalizer.class);

    private final PendingReconciliationRepository pendingRepository;
    private final MatchingStateService matchingStateService;
    private final ReconciliationProcessor reconciliationProcessor;
    private final MatchResultRepository matchResultRepository;
    private final PhaseThreeCaseClient phaseThreeCaseClient;

    public PendingReconciliationFinalizer(
            PendingReconciliationRepository pendingRepository,
            MatchingStateService matchingStateService,
            MatchResultRepository matchResultRepository) {

        this.pendingRepository = pendingRepository;
        this.matchingStateService = matchingStateService;
        this.matchResultRepository = matchResultRepository;
        this.reconciliationProcessor = new ReconciliationProcessor();
        this.phaseThreeCaseClient = new PhaseThreeCaseClient();
    }

    @Scheduled(
            fixedDelayString =
                    "${reconciliation.pending.finalizer-interval-ms:15000}"
    )
    @Transactional
    public void finalizeDueReconciliations() {

        List<PendingReconciliation> dueEntries =
                pendingRepository.findDue();

        if (dueEntries.isEmpty()) {
            return;
        }

        Set<String> visitedGroups = new HashSet<>();

        for (PendingReconciliation pending : dueEntries) {

            String groupKey = groupKey(pending);

            if (!visitedGroups.add(groupKey)) {
                continue;
            }

            try {

                if (!pendingRepository.tryClaimGroup(groupKey)) {
                    continue;
                }

                if (hasSettlementId(pending)
                        && !pendingRepository.isSettlementGroupDue(
                                pending.settlementId())) {
                    continue;
                }

                finalizeGroup(pending);

            } catch (Exception exception) {

                log.error(
                        "Failed to finalize pending reconciliation group {}",
                        groupKey,
                        exception
                );
            }
        }
    }

    private void finalizeGroup(PendingReconciliation pending) {

        MatchingState state = matchingStateService.getState();

        List<CanonicalTransactionRecord> groupTransactions =
                findGroupTransactions(pending, state);

        if (groupTransactions.isEmpty()) {

            log.warn(
                    "No matching-state transaction found for pending group {}",
                    groupKey(pending)
            );

            return;
        }

        List<CanonicalTransactionRecord> unresolvedTransactions =
                groupTransactions.stream()
                        .filter(transaction ->
                                !state.isReconciled(
                                        transaction.getEventId()))
                        .toList();

        if (unresolvedTransactions.isEmpty()) {
            markGroupFinalized(groupTransactions, false);
            return;
        }

        CanonicalTransactionRecord representative =
                unresolvedTransactions.get(0);

        List<MatchingResult> results =
                reconciliationProcessor.process(
                        representative,
                        state
                );

        MatchingResult successfulResult =
                findSuccessfulResult(results);

        if (successfulResult != null) {

            matchResultRepository.saveResults(
                    List.of(successfulResult),
                    representative,
                    state
            );

            matchingStateService.persistReconciled(state);

            Set<String> matchedEventIds =
                    resolveMatchedEventIds(
                            successfulResult,
                            groupTransactions
                    );

            pendingRepository.markFinalizedForEvents(
                    matchedEventIds,
                    false
            );

            log.info(
                    "Settlement group {} reconciled successfully",
                    groupKey(pending)
            );

            return;
        }

        MatchingResult unmatchedResult =
                createUnmatchedGroupResult(unresolvedTransactions);

        matchResultRepository.saveResults(
                List.of(unmatchedResult),
                representative,
                state
        );

        boolean caseCreated =
                phaseThreeCaseClient.createCase(unmatchedResult);

        if (!caseCreated) {

            log.warn(
                    "Phase 5 handoff failed for pending group {}. " +
                    "The group remains pending for retry.",
                    groupKey(pending)
            );

            return;
        }

        markGroupFinalized(unresolvedTransactions, true);

        log.info(
                "Created one Phase 5 case for pending group {}",
                groupKey(pending)
        );
    }

    private List<CanonicalTransactionRecord> findGroupTransactions(
            PendingReconciliation pending,
            MatchingState state) {

        List<CanonicalTransactionRecord> transactions =
                new ArrayList<>();

        if (hasSettlementId(pending)) {

            addSettlementTransactions(
                    transactions,
                    state.getGatewayTransactions(),
                    pending.settlementId()
            );

            addSettlementTransactions(
                    transactions,
                    state.getBankTransactions(),
                    pending.settlementId()
            );

        } else {

            findByEventId(pending.eventId(), state)
                    .ifPresent(transactions::add);
        }

        transactions.sort(
                Comparator.comparing(
                        CanonicalTransactionRecord::getEventId,
                        Comparator.nullsLast(String::compareTo)
                )
        );

        return transactions;
    }

    private void addSettlementTransactions(
            List<CanonicalTransactionRecord> destination,
            List<CanonicalTransactionRecord> source,
            String settlementId) {

        for (CanonicalTransactionRecord transaction : source) {

            if (transaction == null
                    || transaction.getEventId() == null
                    || transaction.getTransactionId() == null
                    || !settlementId.equals(
                            transaction.getSettlementId())) {
                continue;
            }

            boolean alreadyAdded = destination.stream()
                    .anyMatch(existing ->
                            transaction.getEventId().equals(
                                    existing.getEventId()));

            if (!alreadyAdded) {
                destination.add(transaction);
            }
        }
    }

    private java.util.Optional<CanonicalTransactionRecord> findByEventId(
            String eventId,
            MatchingState state) {

        if (eventId == null) {
            return java.util.Optional.empty();
        }

        return java.util.stream.Stream.concat(
                        state.getGatewayTransactions().stream(),
                        state.getBankTransactions().stream()
                )
                .filter(transaction ->
                        eventId.equals(transaction.getEventId()))
                .findFirst();
    }

    private MatchingResult findSuccessfulResult(
            List<MatchingResult> results) {

        if (results == null) {
            return null;
        }

        return results.stream()
                .filter(this::isSuccessful)
                .findFirst()
                .orElse(null);
    }

    private MatchingResult createUnmatchedGroupResult(
            List<CanonicalTransactionRecord> transactions) {

        List<CanonicalTransactionRecord> gateways =
                transactions.stream()
                        .filter(transaction ->
                                "PAYMENT_GATEWAY".equals(
                                        transaction.getSource()))
                        .toList();

        List<CanonicalTransactionRecord> banks =
                transactions.stream()
                        .filter(transaction ->
                                "BANK".equals(transaction.getSource()))
                        .toList();

        List<String> gatewayTransactionIds =
                gateways.stream()
                        .map(CanonicalTransactionRecord::getTransactionId)
                        .filter(id -> id != null && !id.isBlank())
                        .distinct()
                        .sorted()
                        .toList();

        List<String> bankTransactionIds =
                banks.stream()
                        .map(CanonicalTransactionRecord::getTransactionId)
                        .filter(id -> id != null && !id.isBlank())
                        .distinct()
                        .sorted()
                        .toList();

        List<String> gatewayEventIds =
                gateways.stream()
                        .map(CanonicalTransactionRecord::getEventId)
                        .filter(id -> id != null && !id.isBlank())
                        .distinct()
                        .sorted()
                        .toList();

        List<String> bankEventIds =
                banks.stream()
                        .map(CanonicalTransactionRecord::getEventId)
                        .filter(id -> id != null && !id.isBlank())
                        .distinct()
                        .sorted()
                        .toList();

        if (gatewayEventIds.isEmpty() && bankEventIds.isEmpty()) {
            throw new IllegalStateException(
                    "Cannot create unmatched result without canonical event IDs"
            );
        }

        MatchingResult result = new MatchingResult(
                "UNMATCHED",
                gatewayTransactionIds.isEmpty()
                        ? null
                        : String.join(",", gatewayTransactionIds),
                bankTransactionIds.isEmpty()
                        ? null
                        : String.join(",", bankTransactionIds),
                "NO_MATCH",
                0.0,
                0,
                "No complete reconciliation match was found before the settlement waiting period expired"
        );

        result.setGatewayEventId(
                gatewayEventIds.isEmpty()
                        ? null
                        : String.join(",", gatewayEventIds)
        );

        result.setBankEventId(
                bankEventIds.isEmpty()
                        ? null
                        : String.join(",", bankEventIds)
        );

        return result;
    }

    private Set<String> resolveMatchedEventIds(
            MatchingResult result,
            List<CanonicalTransactionRecord> transactions) {

        Set<String> eventIds = new HashSet<>();

        List<String> gatewayIds =
                splitTransactionIds(result.getGatewayTransactionId());

        List<String> bankIds =
                splitTransactionIds(result.getBankTransactionId());

        for (CanonicalTransactionRecord transaction : transactions) {

            if (transaction == null
                    || transaction.getEventId() == null) {
                continue;
            }

            if ("PAYMENT_GATEWAY".equals(transaction.getSource())
                    && gatewayIds.contains(
                            transaction.getTransactionId())) {
                eventIds.add(transaction.getEventId());
            }

            if ("BANK".equals(transaction.getSource())
                    && bankIds.contains(
                            transaction.getTransactionId())) {
                eventIds.add(transaction.getEventId());
            }
        }

        return eventIds;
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

    private void markGroupFinalized(
            List<CanonicalTransactionRecord> transactions,
            boolean caseCreated) {

        Set<String> eventIds = new HashSet<>();

        for (CanonicalTransactionRecord transaction : transactions) {

            if (transaction != null
                    && transaction.getEventId() != null) {
                eventIds.add(transaction.getEventId());
            }
        }

        pendingRepository.markFinalizedForEvents(
                eventIds,
                caseCreated
        );
    }

    private String groupKey(PendingReconciliation pending) {

        if (hasSettlementId(pending)) {
            return "SETTLEMENT:" + pending.settlementId();
        }

        return "EVENT:" + pending.eventId();
    }

    private boolean hasSettlementId(PendingReconciliation pending) {

        return pending != null
                && pending.settlementId() != null
                && !pending.settlementId().isBlank();
    }

    private boolean isSuccessful(MatchingResult result) {

        return result != null
                && ("MATCHED".equals(result.getStatus())
                || "MATCHED_WITH_DIFFERENCE".equals(
                        result.getStatus()));
    }
}
