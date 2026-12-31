package com.reconiq.reporting.transactions;

import static com.reconiq.reporting.common.UnavailableReason.NO_DATA_YET;
import static com.reconiq.reporting.common.UnavailableReason.RAW_EVENT_NOT_FOUND;
import static com.reconiq.reporting.common.UnavailableReason.SOURCE_NOT_READY;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.reconiq.reporting.common.Available;
import com.reconiq.reporting.common.NotFoundException;
import com.reconiq.reporting.common.PageParams;
import com.reconiq.reporting.common.PageResult;
import com.reconiq.reporting.common.SourceNotReadyException;
import com.reconiq.reporting.common.SourceTables;
import com.reconiq.reporting.common.SqlWhere;
import com.reconiq.reporting.ingestion.IngestionSource;
import com.reconiq.reporting.matching.MatchDtos.MatchSummary;
import com.reconiq.reporting.matching.MatchingService;
import com.reconiq.reporting.transactions.TransactionDtos.Latency;
import com.reconiq.reporting.transactions.TransactionDtos.RawEvent;
import com.reconiq.reporting.transactions.TransactionDtos.TransactionDetail;
import com.reconiq.reporting.transactions.TransactionDtos.TransactionRow;
import com.reconiq.reporting.transactions.TransactionDtos.TransactionStats;

/**
 * Page 2 (part 7.2.1). Every list and chart reads Phase 2's table, so without it these endpoints answer 503.
 * Match results come from Phase 3's table and are optional, except when filtering by one.
 */
@Service
public class TransactionsService {

    static final int TOP_MERCHANTS = 10;

    private final TransactionsRepository repository;
    private final IngestionSource ingestion;
    private final SourceTables tables;
    private final MatchingService matching;

    public TransactionsService(TransactionsRepository repository, IngestionSource ingestion, SourceTables tables,
            MatchingService matching) {
        this.repository = repository;
        this.ingestion = ingestion;
        this.tables = tables;
        this.matching = matching;
    }

    public TransactionStats stats(TransactionFilter filter) {
        requireSources(filter);
        SqlWhere where = filter.where();
        Available<Latency> latency;
        if (!ingestion.isAvailable()) {
            latency = Available.unavailable(SOURCE_NOT_READY);
        } else {
            Optional<Latency> l = ingestion.normalizationLatency(where);
            latency = l.isPresent() ? Available.of(l.get()) : Available.unavailable(NO_DATA_YET);
        }
        return new TransactionStats(
                repository.countBy("c.source", where),
                repository.countBy("c.canonical_status", where),
                repository.amountByCurrency(where),
                repository.countWithoutAmount(where),
                repository.topMerchants(where, TOP_MERCHANTS),
                latency);
    }

    public PageResult<TransactionRow> list(TransactionFilter filter, TransactionSort sort, PageParams page) {
        requireSources(filter);
        SqlWhere where = filter.where();
        List<TransactionRow> rows = repository.page(where, sort, page);
        Map<String, String> statuses = matching.latestStatus(rows.stream().map(TransactionRow::eventId).toList());
        List<TransactionRow> items = rows.stream().map(row -> row.withMatchStatus(statuses.get(row.eventId()))).toList();
        return new PageResult<>(items, page.page(), page.size(), repository.count(where));
    }

    public TransactionDetail detail(String eventId) {
        requireCanonical();
        var canonical = repository.findByEventId(eventId)
                .orElseThrow(() -> new NotFoundException("No transaction with event_id " + eventId));
        Available<RawEvent> raw;
        if (!ingestion.isAvailable()) {
            raw = Available.unavailable(SOURCE_NOT_READY);
        } else {
            raw = ingestion.findRaw(eventId).map(Available::of)
                    .orElseGet(() -> Available.unavailable(RAW_EVENT_NOT_FOUND));
        }
        return new TransactionDetail(canonical, raw, matching.forEvent(eventId));
    }

    public Available<MatchSummary> reconciliationSummary() {
        return tables.exists(SourceTables.CANONICAL)
                ? matching.summary(repository.count(TransactionFilter.NONE.where()))
                : Available.unavailable(SOURCE_NOT_READY);
    }

    private void requireSources(TransactionFilter filter) {
        requireCanonical();
        if (filter.match() != null && !matching.isAvailable()) {
            throw new SourceNotReadyException("Phase 3's table reconciliation.match_results doesn't exist yet");
        }
    }

    private void requireCanonical() {
        if (!tables.exists(SourceTables.CANONICAL)) {
            throw new SourceNotReadyException(
                    "Phase 2's table normalization.canonical_transactions doesn't exist yet");
        }
    }
}
