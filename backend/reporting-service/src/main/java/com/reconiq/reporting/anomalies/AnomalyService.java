package com.reconiq.reporting.anomalies;

import static com.reconiq.reporting.common.UnavailableReason.NO_DATA_YET;
import static com.reconiq.reporting.common.UnavailableReason.SOURCE_NOT_READY;

import org.springframework.stereotype.Service;

import com.reconiq.reporting.anomalies.AnomalyDtos.AnomaliesSummary;
import com.reconiq.reporting.anomalies.AnomalyDtos.AnomalyDetail;
import com.reconiq.reporting.anomalies.AnomalyDtos.AnomalyRow;
import com.reconiq.reporting.anomalies.AnomalyDtos.AnomalyStats;
import com.reconiq.reporting.anomalies.AnomalyDtos.Totals;
import com.reconiq.reporting.common.Available;
import com.reconiq.reporting.common.NotFoundException;
import com.reconiq.reporting.common.PageParams;
import com.reconiq.reporting.common.PageResult;
import com.reconiq.reporting.common.Rates;
import com.reconiq.reporting.common.SourceNotReadyException;
import com.reconiq.reporting.common.SourceTables;
import com.reconiq.reporting.common.SqlWhere;
import com.reconiq.reporting.investigations.InvestigationRepository;

/** The Anomalies page (part 7.6.4), read from the results Phase 6 stores. */
@Service
public class AnomalyService {

    static final int TOP_MERCHANTS = 10;

    private final AnomalyRepository repository;
    private final InvestigationRepository investigations;
    private final SourceTables tables;

    public AnomalyService(AnomalyRepository repository, InvestigationRepository investigations, SourceTables tables) {
        this.repository = repository;
        this.investigations = investigations;
        this.tables = tables;
    }

    public AnomaliesSummary summary() {
        Available<Long> cases = tables.exists(SourceTables.CASES)
                ? Available.of(investigations.countFromAnomalies())
                : Available.unavailable(SOURCE_NOT_READY);
        return new AnomaliesSummary(cases, stats());
    }

    public PageResult<AnomalyRow> list(AnomalyFilter filter, PageParams page) {
        requireAnomalies();
        SqlWhere where = filter.where();
        return new PageResult<>(repository.page(where, page), page.page(), page.size(), repository.count(where));
    }

    public AnomalyDetail detail(String eventId) {
        requireAnomalies();
        AnomalyRow latest = repository.findLatest(eventId)
                .orElseThrow(() -> new NotFoundException("No anomaly result for event_id " + eventId));
        return new AnomalyDetail(latest, repository.history(eventId), tables.exists(SourceTables.CASES)
                ? Available.of(repository.casesFor(eventId))
                : Available.unavailable(SOURCE_NOT_READY));
    }

    private Available<AnomalyStats> stats() {
        if (!ready()) {
            return Available.unavailable(SOURCE_NOT_READY);
        }
        Totals totals = repository.totals();
        if (totals.scored() == 0) {
            return Available.unavailable(NO_DATA_YET);
        }
        return Available.of(new AnomalyStats(
                totals.scored(),
                totals.flagged(),
                Rates.ratio(totals.flagged(), totals.scored()),
                totals.flaggedByPattern(),
                totals.flagged() - totals.flaggedByPattern(),
                repository.scoreDistribution(),
                repository.flaggedByPattern(),
                repository.flaggedByMerchant(TOP_MERCHANTS),
                totals.lastScoredAt()));
    }

    /** Phase 6's results point at Phase 2's rows, so both tables are needed. */
    private boolean ready() {
        return tables.exists(SourceTables.ANOMALY_RESULTS) && tables.exists(SourceTables.CANONICAL);
    }

    private void requireAnomalies() {
        if (!ready()) {
            throw new SourceNotReadyException("Phase 6's table anomaly_detection.anomaly_results doesn't exist yet");
        }
    }
}
