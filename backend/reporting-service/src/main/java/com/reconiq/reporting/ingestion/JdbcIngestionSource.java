package com.reconiq.reporting.ingestion;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.reconiq.reporting.common.SourceTables;

/** Reads Phase 1's table ingestion.raw_transaction_events directly (read-only role). */
@Component
public class JdbcIngestionSource implements IngestionSource {

    private final JdbcTemplate jdbc;
    private final SourceTables tables;

    public JdbcIngestionSource(JdbcTemplate jdbc, SourceTables tables) {
        this.jdbc = jdbc;
        this.tables = tables;
    }

    @Override
    public boolean isAvailable() {
        return tables.exists(SourceTables.RAW_EVENTS);
    }

    @Override
    public long countEvents() {
        Long count = jdbc.queryForObject("SELECT count(*) FROM ingestion.raw_transaction_events", Long.class);
        return count == null ? 0 : count;
    }
}
