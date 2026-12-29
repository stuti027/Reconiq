package com.reconiq.reporting.anomalies;

import java.time.Instant;
import java.util.List;

import com.reconiq.reporting.common.Available;
import com.reconiq.reporting.common.KeyCount;
import com.reconiq.reporting.common.Money;

/** Response shapes of contract 3.4 (Phase 6 anomalies). */
public final class AnomalyDtos {

    private AnomalyDtos() {
    }

    /** 3.4.1. casesFromAnomalies comes from Phase 4's table, the rest from Phase 6's. */
    public record AnomaliesSummary(Available<Long> casesFromAnomalies, Available<AnomalyStats> anomalies) {
    }

    /**
     * Every number counts a transaction once, by its latest result.
     * flaggedByPattern: at least one pattern rule fired. flaggedByScoreOnly: only the model score was too high.
     */
    public record AnomalyStats(
            long scored,
            long flagged,
            double anomalyRate,
            long flaggedByPattern,
            long flaggedByScoreOnly,
            List<ScoreBucket> scoreDistribution,
            List<KeyCount> byPattern,
            List<KeyCount> topMerchants,
            Instant lastScoredAt) {
    }

    /** Transactions with from <= anomaly score < to. The last bucket includes 1. */
    public record ScoreBucket(double from, double to, long flagged, long notFlagged) {
    }

    public record Totals(long scored, long flagged, long flaggedByPattern, Instant lastScoredAt) {
    }

    /** 3.4.2: the transaction with its latest result. */
    public record AnomalyRow(
            String eventId,
            String transactionId,
            String source,
            String merchantId,
            Money amount,
            Instant eventTimestamp,
            Double anomalyScore,
            Double patternScore,
            boolean isAnomaly,
            List<String> patternCodes,
            Instant scoredAt) {
    }

    /** 3.4.3: one stored result. */
    public record AnomalyResult(
            long anomalyId,
            Double anomalyScore,
            Double patternScore,
            boolean isAnomaly,
            String detectionMethod,
            List<String> patternCodes,
            String modelVersion,
            Instant scoredAt) {
    }

    /** 3.4.3: an investigation opened for this event by Phase 6. */
    public record LinkedCase(String caseId, String status, String resultStatus) {
    }

    /** 3.4.3: results newest first. */
    public record AnomalyDetail(AnomalyRow transaction, List<AnomalyResult> results, Available<List<LinkedCase>> cases) {
    }
}
