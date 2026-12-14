package com.reconiq.reconciliation.audit;

import java.util.List;

/** Paginated audit list returned by GET /api/admin/audit. */
public record AuditPageResponse(
        List<AuditRecordResponse> items,
        int page,
        int size,
        long total,
        long totalRecords,
        int totalPages) {
}
