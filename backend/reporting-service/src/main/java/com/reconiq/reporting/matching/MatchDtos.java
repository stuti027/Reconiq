package com.reconiq.reporting.matching;

import java.time.Instant;
import java.util.List;

import com.reconiq.reporting.common.Available;
import com.reconiq.reporting.common.KeyCount;

/** Response shapes built from Phase 3's stored match results (contract 2.8 and 2.9). */
public final class MatchDtos {

    private MatchDtos() {
    }

    /** 2.8: one stored result that involves the event. One side is null when no counterpart was found. */
    public record MatchResult(
            String status,
            String strategy,
            String gatewayEventId,
            String bankEventId,
            Instant matchedAt) {
    }

    /**
     * 2.9. transactions = all canonical rows; withResult = those Phase 3 has stored a result for.
     * byStatus and byStrategy count each transaction once, by its latest result.
     */
    public record MatchSummary(
            long transactions,
            long withResult,
            Available<Double> matchRate,
            List<KeyCount> byStatus,
            List<KeyCount> byStrategy) {
    }
}
