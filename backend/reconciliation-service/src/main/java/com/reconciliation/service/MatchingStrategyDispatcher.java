
package com.reconciliation.service;

import com.reconciliation.model.CanonicalTransactionRecord;
import com.reconciliation.model.MatchingResult;

import java.time.Duration;

public class MatchingStrategyDispatcher {

    private final ReconciliationMatchingEngine matchingEngine;
    private static final long TIME_WINDOW_SECONDS = 300;
    private static final double ALLOWED_DIFFERENCE = 50.00;

    public MatchingStrategyDispatcher() {
        this.matchingEngine = new ReconciliationMatchingEngine();
    }

    public MatchingResult match(
            CanonicalTransactionRecord gateway,
            CanonicalTransactionRecord bank) {

        if (gateway == null || bank == null) {
            return null;
        }

        boolean sameBusinessIdentity =
                sameTransactionId(gateway, bank)
                || sameReferenceId(gateway, bank)
                || sameReferenceKey(gateway, bank)
                || sameSettlementId(gateway, bank);

        if (sameBusinessIdentity
                && gateway.getCanonicalStatus() != null
                && bank.getCanonicalStatus() != null
                && !gateway.getCanonicalStatus().equals(
                        bank.getCanonicalStatus())) {

            return new MatchingResult(
                    "UNMATCHED",
                    gateway.getTransactionId(),
                    bank.getTransactionId(),
                    "STATUS",
                    amountDifference(gateway, bank),
                    0,
                    "Status mismatch"
            );
        }

        if (sameBusinessIdentity && !hasAmount(gateway, bank)) {
            return new MatchingResult(
                    "UNMATCHED",
                    gateway.getTransactionId(),
                    bank.getTransactionId(),
                    "MISSING_AMOUNT",
                    0.0,
                    0,
                    "Missing amount"
            );
        }

        if (sameBusinessIdentity
                && gateway.getCurrency() != null
                && bank.getCurrency() != null
                && !sameCurrency(gateway, bank)) {

            return new MatchingResult(
                    "UNMATCHED",
                    gateway.getTransactionId(),
                    bank.getTransactionId(),
                    "CURRENCY",
                    amountDifference(gateway, bank),
                    0,
                    "Currency mismatch"
            );
        }

        /*
         * Shared settlement fee tolerance.
         *
         * A settlement ID is a valid business link even when the
         * gateway and bank reference IDs differ.
         *
         * Only accept a difference within the existing ₹50 tolerance.
         * Larger differences continue through the other strategies.
         */
        if (sameSettlementId(gateway, bank)
                && hasAmount(gateway, bank)
                && sameCurrency(gateway, bank)
                && !sameAmount(gateway, bank)) {

            double difference = amountDifference(gateway, bank);

            if (Math.abs(difference) <= ALLOWED_DIFFERENCE) {
                return new MatchingResult(
                        "MATCHED_WITH_DIFFERENCE",
                        gateway.getTransactionId(),
                        bank.getTransactionId(),
                        "PARTIAL_AMOUNT",
                        difference,
                        0,
                        "Settlement amount difference within allowed threshold"
                );
            }
        }

        if (sameTransactionId(gateway, bank)
                && hasAmount(gateway, bank)
                && sameReferenceId(gateway, bank)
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

        if (!sameTransactionId(gateway, bank)
                && hasAmount(gateway, bank)
                && sameReferenceId(gateway, bank)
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

            if (result != null && "MATCHED".equals(result.getStatus())) {
                return result;
            }
        }

        if (hasAmount(gateway, bank)
                && sameReferenceId(gateway, bank)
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
                    && "MATCHED_WITH_DIFFERENCE".equals(result.getStatus())) {
                return result;
            }
        }

        if (hasAmount(gateway, bank)
                && sameReferenceId(gateway, bank)
                && sameCurrency(gateway, bank)
                && sameAmount(gateway, bank)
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
                && hasReferenceKey(gateway, bank)
                && sameCurrency(gateway, bank)) {

            return matchingEngine.fuzzyMatch(
                    gateway.getTransactionId(),
                    bank.getTransactionId(),
                    gateway.getReferenceKey(),
                    bank.getReferenceKey(),
                    gateway.getAmount().doubleValue(),
                    bank.getAmount().doubleValue(),
                    gateway.getCurrency(),
                    bank.getCurrency()
            );
        }

        return null;
    }

    private boolean sameReferenceId(
            CanonicalTransactionRecord gateway,
            CanonicalTransactionRecord bank) {

        return gateway.getReferenceId() != null
                && gateway.getReferenceId().equals(bank.getReferenceId());
    }

    private boolean sameReferenceKey(
            CanonicalTransactionRecord gateway,
            CanonicalTransactionRecord bank) {

        return gateway.getReferenceKey() != null
                && bank.getReferenceKey() != null
                && gateway.getReferenceKey().equals(bank.getReferenceKey());
    }

    private boolean sameSettlementId(
            CanonicalTransactionRecord gateway,
            CanonicalTransactionRecord bank) {

        return gateway.getSettlementId() != null
                && !gateway.getSettlementId().isBlank()
                && gateway.getSettlementId().equals(bank.getSettlementId());
    }

    private boolean sameAmount(
            CanonicalTransactionRecord gateway,
            CanonicalTransactionRecord bank) {

        return gateway.getAmount() != null
                && bank.getAmount() != null
                && gateway.getAmount().compareTo(bank.getAmount()) == 0;
    }

    private boolean sameCurrency(
            CanonicalTransactionRecord gateway,
            CanonicalTransactionRecord bank) {

        return gateway.getCurrency() != null
                && gateway.getCurrency().equals(bank.getCurrency());
    }

    private boolean hasAmount(
            CanonicalTransactionRecord gateway,
            CanonicalTransactionRecord bank) {

        return gateway.getAmount() != null
                && bank.getAmount() != null;
    }

    private boolean hasReferenceKey(
            CanonicalTransactionRecord gateway,
            CanonicalTransactionRecord bank) {

        return gateway.getReferenceKey() != null
                && bank.getReferenceKey() != null;
    }

    private String timestamp(CanonicalTransactionRecord transaction) {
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

        try {
            long difference = Math.abs(
                    Duration.between(
                            gateway.getEventTimestamp(),
                            bank.getEventTimestamp()
                    ).getSeconds()
            );

            return difference <= TIME_WINDOW_SECONDS;

        } catch (Exception exception) {
            return false;
        }
    }

    private boolean sameTransactionId(
            CanonicalTransactionRecord gateway,
            CanonicalTransactionRecord bank) {

        return gateway.getTransactionId() != null
                && gateway.getTransactionId().equals(bank.getTransactionId());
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
}
