package com.reconiq.reporting.investigations;

import java.time.Instant;
import java.util.List;

/** Contract 3.3. result is null when investigation.cases.result is null. */
public record InvestigationDetail(
        String caseId,
        String sourcePhase,
        List<String> transactionIds,
        String status,
        StoredResult result,
        Instant receivedAt,
        Instant finishedAt,
        Instant deliveredAt,
        int deliveryAttempts,
        String lastError) {
}
