package com.reconciliation.service;

import com.reconciliation.model.MatchingResult;

public class DuplicateDetectionService {

    /*
     * Backward-compatible method for existing callers.
     */
    public MatchingResult checkDuplicate(
            String transactionId,
            String referenceId,
            String existingTransactionId,
            String existingReferenceId) {

        return checkDuplicate(
                transactionId,
                referenceId,
                null,
                existingTransactionId,
                existingReferenceId,
                null
        );
    }

    /*
     * Duplicate detection using transaction ID,
     * reference ID, and normalized reference key.
     */
    public MatchingResult checkDuplicate(
            String transactionId,
            String referenceId,
            String referenceKey,
            String existingTransactionId,
            String existingReferenceId,
            String existingReferenceKey) {

        boolean transactionIdMatches =
                transactionId != null &&
                transactionId.equals(existingTransactionId);

        boolean referenceIdMatches =
                referenceId != null &&
                referenceId.equals(existingReferenceId);

        boolean referenceKeyMatches =
                referenceKey != null &&
                referenceKey.equals(existingReferenceKey);

        if (transactionIdMatches ||
                referenceIdMatches ||
                referenceKeyMatches) {

            StringBuilder details = new StringBuilder();

            if (transactionIdMatches) {
                details.append("Duplicate transaction ID");
            }

            if (referenceIdMatches) {
                if (details.length() > 0) {
                    details.append("; ");
                }

                details.append("Duplicate reference ID");
            }

            if (referenceKeyMatches) {
                if (details.length() > 0) {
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
}
