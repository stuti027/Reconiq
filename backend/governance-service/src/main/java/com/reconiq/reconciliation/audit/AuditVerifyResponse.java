package com.reconiq.reconciliation.audit;

/** Result of POST /api/admin/audit/verify. */
public record AuditVerifyResponse(int checked, boolean passed, Long firstFailedId) {
}
