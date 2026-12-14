package com.reconiq.reporting.investigations;

import java.time.Instant;

/** Contract 3.2. resultStatus and attempts are null while the case has no result. */
public record InvestigationListItem(
        String caseId,
        String sourcePhase,
        String status,
        String resultStatus,
        Integer attempts,
        Instant receivedAt,
        Instant finishedAt,
        Instant deliveredAt) {
}
