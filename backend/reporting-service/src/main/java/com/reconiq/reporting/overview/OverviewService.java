package com.reconiq.reporting.overview;

import static com.reconiq.reporting.common.UnavailableReason.NO_DATA_YET;
import static com.reconiq.reporting.common.UnavailableReason.PHASE3_RESULTS_NOT_STORED;
import static com.reconiq.reporting.common.UnavailableReason.PHASE5_NOT_PERSISTED;
import static com.reconiq.reporting.common.UnavailableReason.SOURCE_NOT_READY;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.reconiq.reporting.common.Available;
import com.reconiq.reporting.common.SourceTables;
import com.reconiq.reporting.ingestion.IngestionSource;

/**
 * Builds Page 1's overview and funnel. A value whose source table doesn't exist yet is SOURCE_NOT_READY.
 *
 * Switch-on notes (parts 7.6.1 / 7.6.2):
 * - matchRate and the MATCHED stage: when Phase 3 stores its results (proposed table: specification Appendix A),
 *   compute them from the "latest result per event" view.
 * - closedCases and the CLOSED stage: when Phase 5 stores its cases in Postgres, count the CLOSED ones.
 */
@Service
public class OverviewService {

    private final OverviewRepository repository;
    private final IngestionSource ingestion;
    private final SourceTables tables;
    private final Clock clock;

    /** Used by Spring. The second constructor (fixed clock) is for tests; with two, Spring must be told which. */
    @Autowired
    public OverviewService(OverviewRepository repository, IngestionSource ingestion, SourceTables tables) {
        this(repository, ingestion, tables, Clock.systemUTC());
    }

    OverviewService(OverviewRepository repository, IngestionSource ingestion, SourceTables tables, Clock clock) {
        this.repository = repository;
        this.ingestion = ingestion;
        this.tables = tables;
        this.clock = clock;
    }

    public OverviewResponse overview() {
        boolean raw = ingestion.isAvailable();
        boolean canonical = tables.exists(SourceTables.CANONICAL);
        boolean cases = tables.exists(SourceTables.CASES);

        Available<Double> rate;
        if (!cases) {
            rate = Available.unavailable(SOURCE_NOT_READY);
        } else {
            OverviewRepository.ResultTotals totals = repository.resultTotals();
            rate = totals.total() == 0
                    ? Available.unavailable(NO_DATA_YET)
                    : Available.of(ratio(totals.resolved(), totals.total()));
        }

        return new OverviewResponse(
                when(raw, ingestion::countEvents),
                when(canonical, repository::countCanonical),
                when(canonical, repository::countUnmappedStatuses),
                when(cases, repository::casesBySourcePhase),
                when(cases, repository::resultsByStatus),
                rate,
                when(cases, () -> {
                    OverviewRepository.Backlog b = repository.deliveryBacklog();
                    return new OverviewResponse.DeliveryBacklog(b.count(), b.oldestAgeSeconds());
                }),
                when(cases, repository::countFailedLast24h),
                when(canonical, repository::transactionsPerDay),
                Available.unavailable(PHASE3_RESULTS_NOT_STORED),
                Available.unavailable(PHASE5_NOT_PERSISTED),
                Instant.now(clock).truncatedTo(ChronoUnit.SECONDS));
    }

    public FunnelResponse funnel() {
        boolean raw = ingestion.isAvailable();
        boolean canonical = tables.exists(SourceTables.CANONICAL);
        boolean cases = tables.exists(SourceTables.CASES);

        return new FunnelResponse(List.of(
                new FunnelResponse.Stage("INGESTED", "Ingested", when(raw, ingestion::countEvents)),
                new FunnelResponse.Stage("NORMALIZED", "Canonical", when(canonical, repository::countCanonical)),
                new FunnelResponse.Stage("MATCHED", "Matched / unmatched", Available.unavailable(PHASE3_RESULTS_NOT_STORED)),
                new FunnelResponse.Stage("INVESTIGATED", "Investigated", when(cases, repository::countCases)),
                new FunnelResponse.Stage("RESOLVED", "Resolved by agent",
                        when(cases, () -> repository.resultTotals().resolved())),
                new FunnelResponse.Stage("CLOSED", "Closed (Phase 5)", Available.unavailable(PHASE5_NOT_PERSISTED))));
    }

    /** Rate from 0 to 1, rounded to 4 decimals (contract 1.4). */
    static double ratio(long part, long total) {
        return BigDecimal.valueOf(part).divide(BigDecimal.valueOf(total), 4, RoundingMode.HALF_UP).doubleValue();
    }

    private static <T> Available<T> when(boolean sourceExists, Supplier<T> value) {
        return sourceExists ? Available.of(value.get()) : Available.unavailable(SOURCE_NOT_READY);
    }
}
