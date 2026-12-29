package com.reconiq.reporting.ingestion;

import java.util.Optional;

import com.reconiq.reporting.common.SqlWhere;
import com.reconiq.reporting.transactions.TransactionDtos.Latency;
import com.reconiq.reporting.transactions.TransactionDtos.RawEvent;

/**
 * The only way this service reads Phase 1 data. How Phase 1 data reaches the dashboard is still to be decided by
 * Phase 1's owner; if it changes (e.g. Phase 1 serves its own API), write a new implementation of this interface
 * and nothing else changes.
 */
public interface IngestionSource {

    /** False while Phase 1's storage doesn't exist yet. */
    boolean isAvailable();

    /** Number of raw events Phase 1 has stored. */
    long countEvents();

    /** What Phase 1 stored for one event, looked up by event_id (unique), never by transaction_id. */
    Optional<RawEvent> findRaw(String eventId);

    /**
     * Normalization latency (processed_at in Phase 2 minus ingested_at in Phase 1) over the canonical rows that
     * match {@code canonicalWhere}, paired by event_id. Empty when no row pairs up.
     */
    Optional<Latency> normalizationLatency(SqlWhere canonicalWhere);
}
