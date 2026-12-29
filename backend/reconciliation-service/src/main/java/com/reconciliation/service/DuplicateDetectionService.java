
package com.reconciliation.service;

import com.reconciliation.model.MatchingResult;

public class DuplicateDetectionService {

    /*
     * Backward-compatible duplicate detection.
     * A matching transaction ID or reference ID
     * is considered a duplicate.
     */
    public MatchingResult checkDuplicate(
            String transactionId,
            String referenceId,
            String existingTransactionId,
            String existingReferenceId) {

        boolean transactionIdMatches =
                hasText(transactionId)
                && transactionId.equals(existingTransactionId);

        boolean referenceIdMatches =
                hasText(referenceId)
                && referenceId.equals(existingReferenceId);

        return buildResult(
                transactionId,
                existingTransactionId,
                transactionIdMatches,
                referenceIdMatches,
                false
        );
    }

    /*
     * Split-aware duplicate detection.
     * Different explicit references allow separate
     * components to share a transaction ID.
     */
    public MatchingResult checkDuplicate(
            String transactionId,
            String referenceId,
            String referenceKey,
            String existingTransactionId,
            String existingReferenceId,
            String existingReferenceKey) {

        boolean transactionIdMatches =
                hasText(transactionId)
                && transactionId.equals(existingTransactionId);

        boolean referenceIdMatches =
                hasText(referenceId)
                && referenceId.equals(existingReferenceId);

        boolean referenceKeyMatches =
                hasText(referenceKey)
                && referenceKey.equals(existingReferenceKey);

        boolean distinctReferences =
                hasText(referenceId)
                && hasText(existingReferenceId)
                && !referenceId.equals(existingReferenceId);

        boolean distinctReferenceKeys =
                hasText(referenceKey)
                && hasText(existingReferenceKey)
                && !referenceKey.equals(existingReferenceKey);

        boolean duplicate =
                referenceIdMatches
                || referenceKeyMatches
                || (transactionIdMatches
                    && !distinctReferences
                    && !distinctReferenceKeys);

        return buildResult(
                transactionId,
                existingTransactionId,
                duplicate,
                referenceIdMatches,
                referenceKeyMatches,
                transactionIdMatches
        );
    }

    private MatchingResult buildResult(
            String transactionId,
            String existingTransactionId,
            boolean transactionIdMatches,
            boolean referenceIdMatches,
            boolean referenceKeyMatches) {

        boolean duplicate =
                transactionIdMatches || referenceIdMatches
                || referenceKeyMatches;

        return buildResult(
                transactionId,
                existingTransactionId,
                duplicate,
                referenceIdMatches,
                referenceKeyMatches,
                transactionIdMatches
        );
    }

    private MatchingResult buildResult(
            String transactionId,
            String existingTransactionId,
            boolean duplicate,
            boolean referenceIdMatches,
            boolean referenceKeyMatches,
            boolean transactionIdMatches) {

        if (!duplicate) {
            return new MatchingResult(
                    "UNMATCHED",
                    transactionId,
                    existingTransactionId,
                    "DUPLICATE",
                    0.0,
                    0,
                    "No duplicate detected"
            );
        }

        StringBuilder details = new StringBuilder();

        if (transactionIdMatches) {
            details.append("Duplicate transaction ID");
        }

        if (referenceIdMatches) {
            if (!details.isEmpty()) {
                details.append("; ");
            }
            details.append("Duplicate reference ID");
        }

        if (referenceKeyMatches) {
            if (!details.isEmpty()) {
                details.append("; ");
            }
            details.append("Duplicate reference key");
        }

        return new MatchingResult(
                "DUPLICATE",
                transactionId,
                existingTransactionId,
                "DUPLICATE",
                0.0,
                0,
                details.toString()
        );
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
