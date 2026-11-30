package com.reconiq.reporting.transactions;

import static com.reconiq.reporting.common.UnavailableReason.NO_DATA_YET;
import static com.reconiq.reporting.common.UnavailableReason.PHASE3_RESULTS_NOT_STORED;
import static com.reconiq.reporting.common.UnavailableReason.RAW_EVENT_NOT_FOUND;
import static com.reconiq.reporting.common.UnavailableReason.SOURCE_NOT_READY;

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
import com.reconiq.reporting.transactions.TransactionDtos.Latency;
import com.reconiq.reporting.transactions.TransactionDtos.RawEvent;
import com.reconiq.reporting.transactions.TransactionDtos.TransactionDetail;
import com.reconiq.reporting.transactions.TransactionDtos.TransactionRow;
import com.reconiq.reporting.transactions.TransactionDtos.TransactionStats;

/**
 * Page 2 (part 7.2.1). Every list and chart reads Phase 2's table, so without it these endpoints answer 503.
 *
 * Switch-on note (part 7.6.1): when Phase 3 stores its results, fill matchResults in the detail from the "latest
 * result per event" view and the reconciliation summary from the same results.
 */
@Service
public class TransactionsService {

    static final int TOP_MERCHANTS = 10;

    private final TransactionsRepository repository;
    private final IngestionSource ingestion;
    private final SourceTables tables;

    public TransactionsService(TransactionsRepository repository, IngestionSource ingestion, SourceTables tables) {
        this.repository = repository;
        this.ingestion = ingestion;
        this.tables = tables;
    }

    public TransactionStats stats(TransactionFilter filter) {
        requireCanonical();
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
        requireCanonical();
        SqlWhere where = filter.where();
        return new PageResult<>(repository.page(where, sort, page), page.page(), page.size(), repository.count(where));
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
        return new TransactionDetail(canonical, raw, Available.unavailable(PHASE3_RESULTS_NOT_STORED));
    }

    private void requireCanonical() {
        if (!tables.exists(SourceTables.CANONICAL)) {
            throw new SourceNotReadyException(
                    "Phase 2's table normalization.canonical_transactions doesn't exist yet");
        }
    }
}
