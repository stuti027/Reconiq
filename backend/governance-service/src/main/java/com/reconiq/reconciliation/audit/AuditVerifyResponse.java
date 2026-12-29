package com.reconiq.reconciliation.audit;

/**
 * Result of POST /api/admin/audit/verify.
 *
 * @param firstFailedId first record that fails, or null when all pass or when the fault is not at one record
 *                      (the newest records are missing, or the chain head is damaged)
 * @param problem       what went wrong, or null when all pass
 * @param chainLength   number of records the signed chain head says exist (without records older than the chain)
 * @param chainHead     hash of the newest record. Noting it outside the database allows a later comparison.
 */
public record AuditVerifyResponse(
        int checked,
        boolean passed,
        Long firstFailedId,
        Problem problem,
        Long chainLength,
        String chainHead) {

    public enum Problem {
        /** A stored field, hash, or signature was changed. */
        RECORD_ALTERED,
        /** One or more records were deleted: before firstFailedId, or the newest ones when it is null. */
        RECORDS_MISSING,
        /** Records are no longer in the order they were written. */
        ORDER_CHANGED,
        /** A record does not follow from the one before it. */
        LINK_BROKEN,
        /** The signed chain head is missing, altered, or does not match the records. */
        CHAIN_HEAD_INVALID
    }
}
