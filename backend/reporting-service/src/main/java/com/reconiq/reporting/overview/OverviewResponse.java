package com.reconiq.reporting.overview;

import java.time.Instant;
import java.util.List;

import com.reconiq.reporting.common.Available;
import com.reconiq.reporting.common.KeyCount;

/** Contract 2.2: GET /api/reporting/overview. */
public record OverviewResponse(
        Available<Long> eventsIngested,
        Available<Long> canonicalRows,
        Available<Long> unmappedStatuses,
        Available<List<KeyCount>> casesBySourcePhase,
        Available<List<KeyCount>> resultsByStatus,
        Available<Double> agentResolutionRate,
        Available<DeliveryBacklog> deliveryBacklog,
        Available<Long> failedLast24h,
        Available<List<DayCount>> transactionsPerDay,
        Available<Double> matchRate,
        Available<Long> closedCases,
        Instant generatedAt) {

    /** oldestAgeSeconds is null when count is 0. */
    public record DeliveryBacklog(long count, Long oldestAgeSeconds) {
    }
}
