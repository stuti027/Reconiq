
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

import java.util.List;
import java.util.Optional;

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
    public void finalizeDueReconciliations() {

        List<PendingReconciliation> dueEntries =
                pendingRepository.findDue();

        if (dueEntries.isEmpty()) {
            return;
        }

        for (PendingReconciliation pending : dueEntries) {
            try {
                finalizePendingEntry(pending);
            } catch (Exception exception) {
                log.error(
                        "Failed to finalize pending reconciliation for event {}",
                        pending.eventId(),
                        exception
                );
            }
        }
    }

    private void finalizePendingEntry(
            PendingReconciliation pending) {

        MatchingState state = matchingStateService.getState();

        Optional<CanonicalTransactionRecord> transactionOptional =
                findTransaction(pending.eventId(), state);

        if (transactionOptional.isEmpty()) {
            log.warn(
                    "Pending event {} was not found in Redis matching state. " +
                    "It will remain pending.",
                    pending.eventId()
            );
            return;
        }

        CanonicalTransactionRecord transaction =
                transactionOptional.get();

        if (state.isReconciled(transaction.getEventId())) {
            pendingRepository.markFinalized(
                    pending.eventId(),
                    false
            );
            return;
        }

        List<MatchingResult> results =
                reconciliationProcessor.process(transaction, state);

        if (containsSuccessfulResult(results)) {

            matchResultRepository.saveResults(
                    results,
                    transaction,
                    state
            );

            matchingStateService.persistReconciled(state);

            pendingRepository.markFinalized(
                    pending.eventId(),
                    false
            );

            log.info(
                    "Pending event {} was matched before case finalization",
                    pending.eventId()
            );

            return;
        }

        MatchingResult unmatchedResult =
                findUnmatchedResult(results);

        if (unmatchedResult == null) {
            unmatchedResult = createUnmatchedResult(transaction);
            results = List.of(unmatchedResult);
        }

        matchResultRepository.saveResults(
                results,
                transaction,
                state
        );

        boolean caseCreated =
                phaseThreeCaseClient.createCase(unmatchedResult);

        if (caseCreated) {
            pendingRepository.markFinalized(
                    pending.eventId(),
                    true
            );

            log.info(
                    "Finalized pending event {} after successful Phase 5 handoff",
                    pending.eventId()
            );
        } else {
            log.warn(
                    "Phase 5 handoff failed for pending event {}. " +
                    "It will be retried in a later finalizer run.",
                    pending.eventId()
            );
        }
    }

    private Optional<CanonicalTransactionRecord> findTransaction(
            String eventId,
            MatchingState state) {

        if (eventId == null || state == null) {
            return Optional.empty();
        }

        return java.util.stream.Stream.concat(
                        state.getGatewayTransactions().stream(),
                        state.getBankTransactions().stream()
                )
                .filter(transaction ->
                        eventId.equals(transaction.getEventId()))
                .findFirst();
    }

    private boolean containsSuccessfulResult(
            List<MatchingResult> results) {

        if (results == null) {
            return false;
        }

        return results.stream().anyMatch(result ->
                result != null &&
                ("MATCHED".equals(result.getStatus())
                        || "MATCHED_WITH_DIFFERENCE".equals(result.getStatus())
                        || "DUPLICATE".equals(result.getStatus()))
        );
    }

    private MatchingResult findUnmatchedResult(
            List<MatchingResult> results) {

        if (results == null) {
            return null;
        }

        return results.stream()
                .filter(result ->
                        result != null &&
                        "UNMATCHED".equals(result.getStatus()))
                .findFirst()
                .orElse(null);
    }

    private MatchingResult createUnmatchedResult(
            CanonicalTransactionRecord transaction) {

        String gatewayTransactionId =
                "PAYMENT_GATEWAY".equals(transaction.getSource())
                        ? transaction.getTransactionId()
                        : null;

        String bankTransactionId =
                "BANK".equals(transaction.getSource())
                        ? transaction.getTransactionId()
                        : null;

        return new MatchingResult(
                "UNMATCHED",
                gatewayTransactionId,
                bankTransactionId,
                "NO_MATCH",
                0.0,
                0,
                "No matching transaction found before the reconciliation waiting period expired"
        );
    }
}
