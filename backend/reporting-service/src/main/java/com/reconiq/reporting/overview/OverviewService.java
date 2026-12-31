package com.reconiq.reporting.overview;

import static com.reconiq.reporting.common.UnavailableReason.NO_DATA_YET;
import static com.reconiq.reporting.common.UnavailableReason.PHASE5_NOT_PERSISTED;
import static com.reconiq.reporting.common.UnavailableReason.SOURCE_NOT_READY;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.reconiq.reporting.common.Available;
import com.reconiq.reporting.common.Rates;
import com.reconiq.reporting.common.SourceTables;
import com.reconiq.reporting.ingestion.IngestionSource;
import com.reconiq.reporting.matching.MatchingService;

/**
 * Builds Page 1's overview and funnel. A value whose source table doesn't exist yet is SOURCE_NOT_READY.
 *
 * closedCases and the CLOSED stage are not connected to Phase 5 yet (part 7.6.2).
 */
@Service
public class OverviewService {

    private final OverviewRepository repository;
    private final IngestionSource ingestion;
    private final SourceTables tables;
    private final MatchingService matching;
    private final Clock clock;

    /** Used by Spring. The second constructor (fixed clock) is for tests; with two, Spring must be told which. */
    @Autowired
    public OverviewService(OverviewRepository repository, IngestionSource ingestion, SourceTables tables,
            MatchingService matching) {
        this(repository, ingestion, tables, matching, Clock.systemUTC());
    }

    OverviewService(OverviewRepository repository, IngestionSource ingestion, SourceTables tables,
            MatchingService matching, Clock clock) {
        this.repository = repository;
        this.ingestion = ingestion;
        this.tables = tables;
        this.matching = matching;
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
                    : Available.of(Rates.ratio(totals.resolved(), totals.total()));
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
                canonical ? matching.matchRate(repository.countCanonical()) : Available.unavailable(SOURCE_NOT_READY),
                closedCases(),
                Instant.now(clock).truncatedTo(ChronoUnit.SECONDS));
    }

    public FunnelResponse funnel() {
        boolean raw = ingestion.isAvailable();
        boolean canonical = tables.exists(SourceTables.CANONICAL);
        boolean cases = tables.exists(SourceTables.CASES);

        return new FunnelResponse(List.of(
                new FunnelResponse.Stage("INGESTED", "Ingested", when(raw, ingestion::countEvents)),
                new FunnelResponse.Stage("NORMALIZED", "Canonical", when(canonical, repository::countCanonical)),
                new FunnelResponse.Stage("MATCHED", "Matched", matching.matchedTransactions()),
                new FunnelResponse.Stage("INVESTIGATED", "Investigated", when(cases, repository::countCases)),
                new FunnelResponse.Stage("RESOLVED", "Resolved by agent",
                        when(cases, () -> repository.resultTotals().resolved())),
                new FunnelResponse.Stage("CLOSED", "Closed (Phase 5)", closedCases())));
    }

    private Available<Long> closedCases() {
        return tables.exists("resolution.cases")
                ? Available.of(repository.countClosed())
                : Available.unavailable(PHASE5_NOT_PERSISTED);
    }

    private static <T> Available<T> when(boolean sourceExists, Supplier<T> value) {
        return sourceExists ? Available.of(value.get()) : Available.unavailable(SOURCE_NOT_READY);
    }
}
