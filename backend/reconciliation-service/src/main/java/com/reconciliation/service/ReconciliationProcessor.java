
package com.reconciliation.service;

import com.reconciliation.model.CanonicalTransactionRecord;
import com.reconciliation.model.MatchingResult;
import com.reconciliation.model.MatchingState;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ReconciliationProcessor {

    private final MatchingCandidateService candidateService;
    private final MatchingStrategyDispatcher strategyDispatcher;
    private final ReconciliationMatchingEngine matchingEngine;

    public ReconciliationProcessor() {
        this.candidateService = new MatchingCandidateService();
        this.strategyDispatcher = new MatchingStrategyDispatcher();
        this.matchingEngine = new ReconciliationMatchingEngine();
    }

    public List<MatchingResult> process(
            CanonicalTransactionRecord transaction,
            MatchingState state) {

        List<MatchingResult> results = new ArrayList<>();

        if (transaction == null || state == null) {
            return results;
        }

        if (state.isReconciled(transaction.getEventId())) {
            return results;
        }

        MatchingResult duplicateResult = findDuplicate(transaction, state);

        if (duplicateResult != null) {
            results.add(duplicateResult);
            state.markReconciled(transaction.getEventId());
            return results;
        }

        List<CanonicalTransactionRecord> candidates =
                candidateService.findCandidates(transaction, state);

        List<CanonicalTransactionRecord> settlementGroup =
                findSettlementGroup(transaction, state);

        if (hasSettlementId(transaction)
                && isAmbiguousManyToManyGroup(settlementGroup)) {
            return results;
        }

        MatchingResult groupedResult =
                processGroupedMatch(transaction, settlementGroup);

        if (groupedResult != null) {
            populateGroupedEventIds(groupedResult, settlementGroup);
        }

        if (isSuccessful(groupedResult)) {

            results.add(groupedResult);

            markMatchedParticipants(
                    transaction,
                    settlementGroup,
                    groupedResult,
                    state
            );

            return results;
        }

        MatchingResult firstFailure = groupedResult;

        for (CanonicalTransactionRecord candidate : candidates) {

            if (candidate == null
                    || state.isReconciled(candidate.getEventId())) {
                continue;
            }

            CanonicalTransactionRecord gateway;
            CanonicalTransactionRecord bank;

            if ("PAYMENT_GATEWAY".equals(transaction.getSource())) {
                gateway = transaction;
                bank = candidate;
            } else if ("BANK".equals(transaction.getSource())) {
                gateway = candidate;
                bank = transaction;
            } else {
                return results;
            }

            MatchingResult result =
                    strategyDispatcher.match(gateway, bank);

            populateEventIds(result, gateway, bank);

            if (isSuccessful(result)) {

                results.clear();
                results.add(result);

                state.markReconciled(gateway.getEventId());
                state.markReconciled(bank.getEventId());

                return results;
            }

            if (firstFailure == null && result != null) {
                firstFailure = result;
            }
        }

        if (firstFailure != null) {
            results.add(firstFailure);
            return results;
        }

        results.add(createNoMatchResult(transaction));
        return results;
    }

    private List<CanonicalTransactionRecord> findSettlementGroup(
            CanonicalTransactionRecord transaction,
            MatchingState state) {

        List<CanonicalTransactionRecord> group = new ArrayList<>();

        if (!hasSettlementId(transaction)) {
            return group;
        }

        addIfSameSettlement(
                group,
                state.getGatewayTransactions(),
                transaction,
                state
        );

        addIfSameSettlement(
                group,
                state.getBankTransactions(),
                transaction,
                state
        );

        boolean currentEventPresent = group.stream()
                .anyMatch(record ->
                        transaction.getEventId() != null
                                && transaction.getEventId().equals(
                                        record.getEventId()));

        if (!currentEventPresent) {
            group.add(transaction);
        }

        return group;
    }

    private void addIfSameSettlement(
            List<CanonicalTransactionRecord> destination,
            List<CanonicalTransactionRecord> source,
            CanonicalTransactionRecord transaction,
            MatchingState state) {

        if (source == null) {
            return;
        }

        for (CanonicalTransactionRecord candidate : source) {

            if (candidate == null
                    || candidate.getEventId() == null
                    || !hasSettlementId(candidate)
                    || !transaction.getSettlementId().equals(
                            candidate.getSettlementId())) {
                continue;
            }

            if (!candidate.getEventId().equals(transaction.getEventId())
                    && state.isReconciled(candidate.getEventId())) {
                continue;
            }

            boolean alreadyAdded = destination.stream()
                    .anyMatch(existing ->
                            candidate.getEventId().equals(
                                    existing.getEventId()));

            if (!alreadyAdded) {
                destination.add(candidate);
            }
        }
    }

    private MatchingResult processGroupedMatch(
            CanonicalTransactionRecord transaction,
            List<CanonicalTransactionRecord> settlementGroup) {

        if (transaction == null
                || settlementGroup == null
                || settlementGroup.isEmpty()
                || !hasSettlementId(transaction)) {
            return null;
        }

        List<CanonicalTransactionRecord> gatewayTransactions =
                settlementGroup.stream()
                        .filter(record ->
                                "PAYMENT_GATEWAY".equals(record.getSource()))
                        .toList();

        List<CanonicalTransactionRecord> bankTransactions =
                settlementGroup.stream()
                        .filter(record ->
                                "BANK".equals(record.getSource()))
                        .toList();

        if (gatewayTransactions.size() == 1
                && bankTransactions.size() >= 2) {

            CanonicalTransactionRecord gateway =
                    gatewayTransactions.get(0);

            if (!hasAmountAndCurrency(gateway)
                    || !allHaveAmountAndSameCurrency(bankTransactions)) {
                return null;
            }

            List<String> bankIds = new ArrayList<>();
            List<String> bankReferences = new ArrayList<>();
            List<Double> bankAmounts = new ArrayList<>();

            for (CanonicalTransactionRecord bank : bankTransactions) {

                if (bank.getTransactionId() == null) {
                    return null;
                }

                bankIds.add(bank.getTransactionId());
                bankReferences.add(bank.getReferenceId());
                bankAmounts.add(bank.getAmount().doubleValue());
            }

            return matchingEngine.oneToManyMatch(
                    gateway.getTransactionId(),
                    gateway.getReferenceId(),
                    gateway.getAmount().doubleValue(),
                    gateway.getCurrency(),
                    bankIds,
                    bankReferences,
                    bankAmounts,
                    bankTransactions.get(0).getCurrency(),
                    true
            );
        }

        if (gatewayTransactions.size() >= 2
                && bankTransactions.size() == 1) {

            CanonicalTransactionRecord bank =
                    bankTransactions.get(0);

            if (!hasAmountAndCurrency(bank)
                    || !allHaveAmountAndSameCurrency(
                            gatewayTransactions)) {
                return null;
            }

            List<String> gatewayIds = new ArrayList<>();
            List<String> gatewayReferences = new ArrayList<>();
            List<Double> gatewayAmounts = new ArrayList<>();

            for (CanonicalTransactionRecord gateway :
                    gatewayTransactions) {

                if (gateway.getTransactionId() == null) {
                    return null;
                }

                gatewayIds.add(gateway.getTransactionId());
                gatewayReferences.add(gateway.getReferenceId());
                gatewayAmounts.add(gateway.getAmount().doubleValue());
            }

            return matchingEngine.manyToOneMatch(
                    gatewayIds,
                    gatewayReferences,
                    gatewayAmounts,
                    gatewayTransactions.get(0).getCurrency(),
                    bank.getTransactionId(),
                    bank.getReferenceId(),
                    bank.getAmount().doubleValue(),
                    bank.getCurrency(),
                    true
            );
        }

        return null;
    }

    /*
     * Maps the transaction IDs returned by grouped matching
     * to their corresponding canonical event IDs.
     */
    private void populateGroupedEventIds(
            MatchingResult result,
            List<CanonicalTransactionRecord> settlementGroup) {

        if (result == null || settlementGroup == null) {
            return;
        }

        List<String> gatewayTransactionIds =
                splitTransactionIds(result.getGatewayTransactionId());

        List<String> bankTransactionIds =
                splitTransactionIds(result.getBankTransactionId());

        List<String> gatewayEventIds = new ArrayList<>();
        List<String> bankEventIds = new ArrayList<>();

        for (CanonicalTransactionRecord record : settlementGroup) {

            if (record == null
                    || record.getTransactionId() == null
                    || record.getEventId() == null) {
                continue;
            }

            if ("PAYMENT_GATEWAY".equals(record.getSource())
                    && gatewayTransactionIds.contains(
                            record.getTransactionId())) {

                gatewayEventIds.add(record.getEventId());
            }

            if ("BANK".equals(record.getSource())
                    && bankTransactionIds.contains(
                            record.getTransactionId())) {

                bankEventIds.add(record.getEventId());
            }
        }

        if (!gatewayEventIds.isEmpty()) {
            result.setGatewayEventId(
                    String.join(",", gatewayEventIds));
        }

        if (!bankEventIds.isEmpty()) {
            result.setBankEventId(
                    String.join(",", bankEventIds));
        }
    }

    /*
     * Attaches the canonical event IDs to a normal
     * gateway-bank candidate matching result.
     */
    private void populateEventIds(
            MatchingResult result,
            CanonicalTransactionRecord gateway,
            CanonicalTransactionRecord bank) {

        if (result == null) {
            return;
        }

        if (gateway != null) {
            result.setGatewayEventId(gateway.getEventId());
        }

        if (bank != null) {
            result.setBankEventId(bank.getEventId());
        }
    }

    private boolean allHaveAmountAndSameCurrency(
            List<CanonicalTransactionRecord> transactions) {

        if (transactions == null || transactions.isEmpty()) {
            return false;
        }

        String currency = transactions.get(0).getCurrency();

        if (currency == null || currency.isBlank()) {
            return false;
        }

        return transactions.stream()
                .allMatch(transaction ->
                        transaction.getAmount() != null
                                && currency.equals(
                                        transaction.getCurrency()));
    }

    private boolean hasAmountAndCurrency(
            CanonicalTransactionRecord transaction) {

        return transaction != null
                && transaction.getAmount() != null
                && transaction.getCurrency() != null
                && !transaction.getCurrency().isBlank();
    }

    private boolean isAmbiguousManyToManyGroup(
            List<CanonicalTransactionRecord> settlementGroup) {

        long gatewayCount = settlementGroup.stream()
                .filter(record ->
                        "PAYMENT_GATEWAY".equals(record.getSource()))
                .count();

        long bankCount = settlementGroup.stream()
                .filter(record ->
                        "BANK".equals(record.getSource()))
                .count();

        return gatewayCount > 1 && bankCount > 1;
    }

    private MatchingResult findDuplicate(
            CanonicalTransactionRecord transaction,
            MatchingState state) {

        List<CanonicalTransactionRecord> existingTransactions;

        if ("PAYMENT_GATEWAY".equals(transaction.getSource())) {
            existingTransactions = state.getGatewayTransactions();
        } else if ("BANK".equals(transaction.getSource())) {
            existingTransactions = state.getBankTransactions();
        } else {
            return null;
        }

        for (CanonicalTransactionRecord existing : existingTransactions) {

            if (existing == null
                    || existing.getEventId() == null
                    || existing.getEventId().equals(
                            transaction.getEventId())) {
                continue;
            }

            MatchingResult result = matchingEngine.duplicateCheck(
                    transaction.getTransactionId(),
                    transaction.getReferenceId(),
                    transaction.getReferenceKey(),
                    existing.getTransactionId(),
                    existing.getReferenceId(),
                    existing.getReferenceKey()
            );

            if (result != null
                    && "DUPLICATE".equals(result.getStatus())) {
                return result;
            }
        }

        return null;
    }

    private void markMatchedParticipants(
            CanonicalTransactionRecord transaction,
            List<CanonicalTransactionRecord> settlementGroup,
            MatchingResult result,
            MatchingState state) {

        List<String> gatewayIds =
                splitTransactionIds(result.getGatewayTransactionId());

        List<String> bankIds =
                splitTransactionIds(result.getBankTransactionId());

        if ("PAYMENT_GATEWAY".equals(transaction.getSource())
                && gatewayIds.contains(transaction.getTransactionId())) {
            state.markReconciled(transaction.getEventId());
        }

        if ("BANK".equals(transaction.getSource())
                && bankIds.contains(transaction.getTransactionId())) {
            state.markReconciled(transaction.getEventId());
        }

        for (CanonicalTransactionRecord participant : settlementGroup) {

            if (participant == null
                    || participant.getEventId() == null) {
                continue;
            }

            if ("PAYMENT_GATEWAY".equals(participant.getSource())
                    && gatewayIds.contains(
                            participant.getTransactionId())) {
                state.markReconciled(participant.getEventId());
            }

            if ("BANK".equals(participant.getSource())
                    && bankIds.contains(
                            participant.getTransactionId())) {
                state.markReconciled(participant.getEventId());
            }
        }
    }

    private List<String> splitTransactionIds(String transactionIds) {

        if (transactionIds == null || transactionIds.isBlank()) {
            return List.of();
        }

        return Arrays.stream(transactionIds.split(","))
                .map(String::trim)
                .filter(id -> !id.isEmpty())
                .toList();
    }

    private MatchingResult createNoMatchResult(
            CanonicalTransactionRecord transaction) {

        String gatewayTransactionId =
                "PAYMENT_GATEWAY".equals(transaction.getSource())
                        ? transaction.getTransactionId()
                        : null;

        String bankTransactionId =
                "BANK".equals(transaction.getSource())
                        ? transaction.getTransactionId()
                        : null;

        MatchingResult result = new MatchingResult(
                "UNMATCHED",
                gatewayTransactionId,
                bankTransactionId,
                "NO_MATCH",
                0.0,
                0,
                "No matching transaction found"
        );

        if ("PAYMENT_GATEWAY".equals(transaction.getSource())) {
            result.setGatewayEventId(transaction.getEventId());
        } else if ("BANK".equals(transaction.getSource())) {
            result.setBankEventId(transaction.getEventId());
        }

        return result;
    }

    private boolean isSuccessful(MatchingResult result) {

        return result != null
                && ("MATCHED".equals(result.getStatus())
                || "MATCHED_WITH_DIFFERENCE".equals(
                        result.getStatus()));
    }

    private boolean hasSettlementId(
            CanonicalTransactionRecord transaction) {

        return transaction != null
                && transaction.getSettlementId() != null
                && !transaction.getSettlementId().isBlank();
    }
}
