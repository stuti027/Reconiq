
package com.reconciliation.service;

import com.reconciliation.model.CanonicalTransactionRecord;
import com.reconciliation.model.MatchingResult;

import java.time.Duration;

public class MatchingStrategyDispatcher {

    private static final long TIME_WINDOW_SECONDS = 300;

    private final ReconciliationMatchingEngine matchingEngine;

    public MatchingStrategyDispatcher() {
        this.matchingEngine = new ReconciliationMatchingEngine();
    }

    public MatchingResult match(
            CanonicalTransactionRecord gateway,
            CanonicalTransactionRecord bank) {

        if (gateway == null || bank == null) {
            return null;
        }

        boolean sameTransaction =
                sameTransactionId(gateway, bank);

        boolean sameReference =
                sameReferenceId(gateway, bank);

        boolean sameReferenceKey =
                sameReferenceKey(gateway, bank);

        boolean sameSettlement =
                sameSettlementId(gateway, bank);

        boolean sameBusinessIdentity =
                sameTransaction || sameReference
                        || sameReferenceKey || sameSettlement;

        String gatewayStatus = normalizedStatus(
            gateway.getCanonicalStatus());

        String bankStatus = normalizedStatus(
            bank.getCanonicalStatus());

        if (sameBusinessIdentity
                && gatewayStatus != null
                && bankStatus != null
                && !gatewayStatus.equals("UNKNOWN")
                && !bankStatus.equals("UNKNOWN")
                && !gatewayStatus.equals(bankStatus)) {

            return unmatched(
                    gateway,
                    bank,
                    "STATUS",
                    "Status mismatch"
            );
        }

        if (sameBusinessIdentity && !hasAmount(gateway, bank)) {
            return unmatched(
                    gateway,
                    bank,
                    "MISSING_AMOUNT",
                    "Missing amount"
            );
        }

        if (sameBusinessIdentity
                && gateway.getCurrency() != null
                && bank.getCurrency() != null
                && !sameCurrency(gateway, bank)) {

            return unmatched(
                    gateway,
                    bank,
                    "CURRENCY",
                    "Currency mismatch"
            );
        }

        /*
         * A shared settlement ID is a valid link when individual
         * reference IDs differ. The partial amount service owns the
         * configured amount tolerance.
         */
        if (sameSettlement
                && hasAmount(gateway, bank)
                && sameCurrency(gateway, bank)
                && !sameAmount(gateway, bank)) {

            MatchingResult result =
                    matchingEngine.partialAmountMatch(
                            gateway.getTransactionId(),
                            bank.getTransactionId(),
                            gateway.getReferenceId(),
                            bank.getReferenceId(),
                            gateway.getAmount().doubleValue(),
                            bank.getAmount().doubleValue(),
                            gateway.getCurrency(),
                            bank.getCurrency(),
                            true
                    );

            if (result != null
                    && "MATCHED_WITH_DIFFERENCE".equals(
                            result.getStatus())) {
                return result;
            }
        }

        if (sameTransaction
                && sameReference
                && hasAmount(gateway, bank)
                && sameAmount(gateway, bank)
                && sameCurrency(gateway, bank)
                && timestampsWithinWindow(gateway, bank)) {

            return matchingEngine.exactMatch(
                    gateway.getTransactionId(),
                    bank.getTransactionId(),
                    gateway.getReferenceId(),
                    bank.getReferenceId(),
                    gateway.getAmount().doubleValue(),
                    bank.getAmount().doubleValue(),
                    gateway.getCurrency(),
                    bank.getCurrency(),
                    timestamp(gateway),
                    timestamp(bank)
            );
        }

        if (!sameTransaction
                && sameReference
                && hasAmount(gateway, bank)
                && sameAmount(gateway, bank)
                && sameCurrency(gateway, bank)
                && timestampsWithinWindow(gateway, bank)) {

            MatchingResult result = matchingEngine.oneToOneMatch(
                    gateway.getTransactionId(),
                    bank.getTransactionId(),
                    gateway.getReferenceId(),
                    bank.getReferenceId(),
                    gateway.getAmount().doubleValue(),
                    bank.getAmount().doubleValue(),
                    gateway.getCurrency(),
                    bank.getCurrency(),
                    timestamp(gateway),
                    timestamp(bank)
            );

            if (isSuccessful(result)) {
                return result;
            }
        }

        /*
         * If references differ but settlement ID, amount and currency
         * agree, accept the one-to-one settlement match within the
         * configured time window.
         */
        if (sameSettlement
                && !sameReference
                && hasAmount(gateway, bank)
                && sameAmount(gateway, bank)
                && sameCurrency(gateway, bank)
                && timestampsWithinWindow(gateway, bank)) {

            return new MatchingResult(
                    "MATCHED",
                    gateway.getTransactionId(),
                    bank.getTransactionId(),
                    "SETTLEMENT",
                    0.0,
                    timeDifferenceSeconds(gateway, bank),
                    "Matched using shared settlement ID"
            );
        }

        if (hasAmount(gateway, bank)
                && sameReference
                && sameCurrency(gateway, bank)
                && !sameAmount(gateway, bank)) {

            MatchingResult result = matchingEngine.partialAmountMatch(
                    gateway.getTransactionId(),
                    bank.getTransactionId(),
                    gateway.getReferenceId(),
                    bank.getReferenceId(),
                    gateway.getAmount().doubleValue(),
                    bank.getAmount().doubleValue(),
                    gateway.getCurrency(),
                    bank.getCurrency()
            );

            if (result != null
                    && "MATCHED_WITH_DIFFERENCE".equals(
                            result.getStatus())) {
                return result;
            }
        }

        if (hasAmount(gateway, bank)
                && sameReference
                && sameAmount(gateway, bank)
                && sameCurrency(gateway, bank)
                && timestampsWithinWindow(gateway, bank)) {

            return matchingEngine.timeWindowMatch(
                    gateway.getTransactionId(),
                    bank.getTransactionId(),
                    gateway.getReferenceId(),
                    bank.getReferenceId(),
                    gateway.getAmount().doubleValue(),
                    bank.getAmount().doubleValue(),
                    gateway.getCurrency(),
                    bank.getCurrency(),
                    timestamp(gateway),
                    timestamp(bank)
            );
        }

        if (hasAmount(gateway, bank)
                && sameReferenceKey
                && sameCurrency(gateway, bank)) {

            MatchingResult result = matchingEngine.fuzzyMatch(
                    gateway.getTransactionId(),
                    bank.getTransactionId(),
                    gateway.getReferenceKey(),
                    bank.getReferenceKey(),
                    gateway.getAmount().doubleValue(),
                    bank.getAmount().doubleValue(),
                    gateway.getCurrency(),
                    bank.getCurrency()
            );

            if (isSuccessful(result)) {
                return result;
            }
        }

        return null;
    }

    private MatchingResult unmatched(
            CanonicalTransactionRecord gateway,
            CanonicalTransactionRecord bank,
            String strategy,
            String details) {

        return new MatchingResult(
                "UNMATCHED",
                gateway.getTransactionId(),
                bank.getTransactionId(),
                strategy,
                amountDifference(gateway, bank),
                timeDifferenceSeconds(gateway, bank),
                details
        );
    }

    private boolean sameTransactionId(
            CanonicalTransactionRecord gateway,
            CanonicalTransactionRecord bank) {

        return gateway.getTransactionId() != null
                && gateway.getTransactionId().equals(
                        bank.getTransactionId());
    }

    private boolean sameReferenceId(
            CanonicalTransactionRecord gateway,
            CanonicalTransactionRecord bank) {

        return gateway.getReferenceId() != null
                && bank.getReferenceId() != null
                && gateway.getReferenceId().equals(
                        bank.getReferenceId());
    }

    private boolean sameReferenceKey(
            CanonicalTransactionRecord gateway,
            CanonicalTransactionRecord bank) {

        return gateway.getReferenceKey() != null
                && bank.getReferenceKey() != null
                && gateway.getReferenceKey().equals(
                        bank.getReferenceKey());
    }

    private boolean sameSettlementId(
            CanonicalTransactionRecord gateway,
            CanonicalTransactionRecord bank) {

        return gateway.getSettlementId() != null
                && !gateway.getSettlementId().isBlank()
                && gateway.getSettlementId().equals(
                        bank.getSettlementId());
    }

    private boolean hasAmount(
            CanonicalTransactionRecord gateway,
            CanonicalTransactionRecord bank) {

        return gateway.getAmount() != null
                && bank.getAmount() != null;
    }

    private boolean sameAmount(
            CanonicalTransactionRecord gateway,
            CanonicalTransactionRecord bank) {

        return hasAmount(gateway, bank)
                && gateway.getAmount().compareTo(
                        bank.getAmount()) == 0;
    }

    private boolean sameCurrency(
            CanonicalTransactionRecord gateway,
            CanonicalTransactionRecord bank) {

        return gateway.getCurrency() != null
                && bank.getCurrency() != null
                && gateway.getCurrency().equals(
                        bank.getCurrency());
    }

    private String timestamp(
            CanonicalTransactionRecord transaction) {

        return transaction.getEventTimestamp() == null
                ? null
                : transaction.getEventTimestamp().toString();
    }

    private boolean timestampsWithinWindow(
            CanonicalTransactionRecord gateway,
            CanonicalTransactionRecord bank) {

        if (gateway.getEventTimestamp() == null
                || bank.getEventTimestamp() == null) {
            return false;
        }

        return timeDifferenceSeconds(gateway, bank)
                <= TIME_WINDOW_SECONDS;
    }

    private long timeDifferenceSeconds(
            CanonicalTransactionRecord gateway,
            CanonicalTransactionRecord bank) {

        if (gateway.getEventTimestamp() == null
                || bank.getEventTimestamp() == null) {
            return 0;
        }

        try {
            return Math.abs(
                    Duration.between(
                            gateway.getEventTimestamp(),
                            bank.getEventTimestamp()
                    ).getSeconds()
            );
        } catch (Exception exception) {
            return Long.MAX_VALUE;
        }
    }

    private double amountDifference(
            CanonicalTransactionRecord gateway,
            CanonicalTransactionRecord bank) {

        if (!hasAmount(gateway, bank)) {
            return 0.0;
        }

        return gateway.getAmount()
                .subtract(bank.getAmount())
                .doubleValue();
    }

    private boolean isSuccessful(MatchingResult result) {

        return result != null
                && ("MATCHED".equals(result.getStatus())
                || "MATCHED_WITH_DIFFERENCE".equals(
                        result.getStatus()));
    }
    private String normalizedStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }

        return status.trim().toUpperCase();
    }
}
