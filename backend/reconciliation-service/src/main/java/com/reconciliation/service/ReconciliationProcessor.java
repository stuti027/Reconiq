
package com.reconciliation.service;

import com.reconciliation.model.CanonicalTransactionRecord;
import com.reconciliation.model.MatchingResult;
import com.reconciliation.model.MatchingState;

import java.util.ArrayList;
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

        List<CanonicalTransactionRecord> settlementCandidates =
                findSettlementCandidates(transaction, candidates, state);

        /*
         * Evaluate settlement groups before individual matching.
         *
         * A shared settlement ID is the grouping identity. Individual
         * reference numbers may legitimately differ between settlement
         * components.
         */
        if (hasSettlementId(transaction)
                && !settlementCandidates.isEmpty()) {

            MatchingResult groupedResult =
                    processGroupedMatch(
                            transaction,
                            settlementCandidates
                    );

            if (groupedResult != null && isSuccessful(groupedResult)) {

                results.add(groupedResult);

                markReconciled(
                        transaction,
                        settlementCandidates,
                        groupedResult,
                        state
                );

                return results;
            }

            /*
             * Do not fall back to individual matching when a settlement
             * group exists but its combined amount does not yet match.
             *
             * The other settlement components may still be arriving.
             * Final unmatched handling is performed by the consumer's
             * settlement-pending lifecycle.
             */
            if (groupedResult != null) {
                return results;
            }
        }

        for (CanonicalTransactionRecord candidate : candidates) {

            CanonicalTransactionRecord gateway;
            CanonicalTransactionRecord bank;

            if ("PAYMENT_GATEWAY".equals(transaction.getSource())) {
                gateway = transaction;
                bank = candidate;
            } else {
                gateway = candidate;
                bank = transaction;
            }

            MatchingResult result =
                    strategyDispatcher.match(gateway, bank);

            if (result != null) {
                results.add(result);

                if (isSuccessful(result)) {
                    state.markReconciled(gateway.getEventId());
                    state.markReconciled(bank.getEventId());
                    break;
                }
            }
        }

        if (results.isEmpty()) {

            String transactionId = transaction.getTransactionId();

            String gatewayTransactionId =
                    "PAYMENT_GATEWAY".equals(transaction.getSource())
                            ? transactionId
                            : null;

            String bankTransactionId =
                    "BANK".equals(transaction.getSource())
                            ? transactionId
                            : null;

            results.add(new MatchingResult(
                    "UNMATCHED",
                    gatewayTransactionId,
                    bankTransactionId,
                    "NO_MATCH",
                    0.0,
                    0,
                    "No matching transaction found"
            ));
        }

        return results;
    }

    private List<CanonicalTransactionRecord> findSettlementCandidates(
            CanonicalTransactionRecord transaction,
            List<CanonicalTransactionRecord> candidates,
            MatchingState state) {

        List<CanonicalTransactionRecord> settlementCandidates =
                new ArrayList<>();

        if (!hasSettlementId(transaction) || candidates == null) {
            return settlementCandidates;
        }

        for (CanonicalTransactionRecord candidate : candidates) {

            if (candidate == null
                    || !hasSettlementId(candidate)
                    || state.isReconciled(candidate.getEventId())) {
                continue;
            }

            if (transaction.getSettlementId().equals(
                    candidate.getSettlementId())) {

                settlementCandidates.add(candidate);
            }
        }

        return settlementCandidates;
    }

    private MatchingResult processGroupedMatch(
            CanonicalTransactionRecord transaction,
            List<CanonicalTransactionRecord> settlementCandidates) {

        if (transaction == null
                || settlementCandidates == null
                || settlementCandidates.isEmpty()
                || !hasSettlementId(transaction)
                || transaction.getAmount() == null
                || transaction.getCurrency() == null) {
            return null;
        }

        if ("PAYMENT_GATEWAY".equals(transaction.getSource())) {

            List<String> bankTransactionIds = new ArrayList<>();
            List<String> bankReferenceIds = new ArrayList<>();
            List<Double> bankAmounts = new ArrayList<>();

            String bankCurrency = null;

            for (CanonicalTransactionRecord bank : settlementCandidates) {

                if (bank.getAmount() == null
                        || bank.getCurrency() == null
                        || bank.getTransactionId() == null) {
                    return null;
                }

                if (bankCurrency == null) {
                    bankCurrency = bank.getCurrency();
                } else if (!bankCurrency.equals(bank.getCurrency())) {
                    return null;
                }

                bankTransactionIds.add(bank.getTransactionId());
                bankReferenceIds.add(bank.getReferenceId());
                bankAmounts.add(bank.getAmount().doubleValue());
            }

            return matchingEngine.oneToManyMatch(
                    transaction.getTransactionId(),
                    transaction.getReferenceId(),
                    transaction.getAmount().doubleValue(),
                    transaction.getCurrency(),
                    bankTransactionIds,
                    bankReferenceIds,
                    bankAmounts,
                    bankCurrency,
                    true
            );
        }

        if ("BANK".equals(transaction.getSource())) {

            List<String> gatewayTransactionIds = new ArrayList<>();
            List<String> gatewayReferenceIds = new ArrayList<>();
            List<Double> gatewayAmounts = new ArrayList<>();

            String gatewayCurrency = null;

            for (CanonicalTransactionRecord gateway : settlementCandidates) {

                if (gateway.getAmount() == null
                        || gateway.getCurrency() == null
                        || gateway.getTransactionId() == null) {
                    return null;
                }

                if (gatewayCurrency == null) {
                    gatewayCurrency = gateway.getCurrency();
                } else if (!gatewayCurrency.equals(gateway.getCurrency())) {
                    return null;
                }

                gatewayTransactionIds.add(gateway.getTransactionId());
                gatewayReferenceIds.add(gateway.getReferenceId());
                gatewayAmounts.add(gateway.getAmount().doubleValue());
            }

            return matchingEngine.manyToOneMatch(
                    gatewayTransactionIds,
                    gatewayReferenceIds,
                    gatewayAmounts,
                    gatewayCurrency,
                    transaction.getTransactionId(),
                    transaction.getReferenceId(),
                    transaction.getAmount().doubleValue(),
                    transaction.getCurrency(),
                    true
            );
        }

        return null;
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

            if (existing.getEventId() != null
                    && existing.getEventId().equals(transaction.getEventId())) {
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

    private void markReconciled(
            CanonicalTransactionRecord transaction,
            List<CanonicalTransactionRecord> candidates,
            MatchingResult result,
            MatchingState state) {

        state.markReconciled(transaction.getEventId());

        /*
         * Only mark the actual transaction IDs included in the successful
         * result. Do not mark every transaction sharing the settlement ID:
         * there may be additional unrelated or unmatched records in it.
         */
        List<String> matchedGatewayIds =
                splitTransactionIds(result.getGatewayTransactionId());

        List<String> matchedBankIds =
                splitTransactionIds(result.getBankTransactionId());

        for (CanonicalTransactionRecord candidate : candidates) {

            if (candidate == null) {
                continue;
            }

            if ("PAYMENT_GATEWAY".equals(candidate.getSource())
                    && matchedGatewayIds.contains(candidate.getTransactionId())) {
                state.markReconciled(candidate.getEventId());
            }

            if ("BANK".equals(candidate.getSource())
                    && matchedBankIds.contains(candidate.getTransactionId())) {
                state.markReconciled(candidate.getEventId());
            }
        }
    }

    private List<String> splitTransactionIds(String transactionIds) {

        if (transactionIds == null || transactionIds.isBlank()) {
            return List.of();
        }

        return List.of(transactionIds.split(",")).stream()
                .map(String::trim)
                .filter(id -> !id.isEmpty())
                .toList();
    }

    private boolean isSuccessful(MatchingResult result) {

        return result != null
                && ("MATCHED".equals(result.getStatus())
                || "MATCHED_WITH_DIFFERENCE".equals(result.getStatus())
                || "DUPLICATE".equals(result.getStatus()));
    }

    private boolean hasSettlementId(
            CanonicalTransactionRecord transaction) {

        return transaction != null
                && transaction.getSettlementId() != null
                && !transaction.getSettlementId().isBlank();
    }
}
