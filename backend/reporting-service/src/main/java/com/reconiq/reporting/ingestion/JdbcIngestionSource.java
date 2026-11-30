package com.reconiq.reporting.ingestion;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reconiq.reporting.common.SourceTables;
import com.reconiq.reporting.common.SqlWhere;
import com.reconiq.reporting.transactions.TransactionDtos.Latency;
import com.reconiq.reporting.transactions.TransactionDtos.RawEvent;

/** Reads Phase 1's table ingestion.raw_transaction_events directly (read-only role). */
@Component
public class JdbcIngestionSource implements IngestionSource {

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final SourceTables tables;
    private final ObjectMapper mapper;

    public JdbcIngestionSource(JdbcTemplate jdbc, NamedParameterJdbcTemplate named, SourceTables tables,
            ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.named = named;
        this.tables = tables;
        this.mapper = mapper;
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

    @Override
    public Optional<RawEvent> findRaw(String eventId) {
        List<RawEvent> rows = jdbc.query("""
                SELECT event_type, ingested_at, raw_payload::text AS raw_payload
                FROM ingestion.raw_transaction_events
                WHERE event_id = ?
                """,
                (rs, i) -> {
                    OffsetDateTime ingested = rs.getObject("ingested_at", OffsetDateTime.class);
                    return new RawEvent(rs.getString("event_type"), ingested == null ? null : ingested.toInstant(),
                            parse(rs.getString("raw_payload")));
                },
                eventId);
        return rows.stream().findFirst();
    }

    @Override
    public Optional<Latency> normalizationLatency(SqlWhere canonicalWhere) {
        String sql = """
                SELECT percentile_cont(0.5) WITHIN GROUP (ORDER BY extract(epoch FROM c.processed_at - r.ingested_at)) AS median_s,
                       max(extract(epoch FROM c.processed_at - r.ingested_at)) AS max_s,
                       count(*) AS n
                FROM normalization.canonical_transactions c
                JOIN ingestion.raw_transaction_events r ON r.event_id = c.event_id
                """ + canonicalWhere.sql();
        return named.query(sql, canonicalWhere.params(), (rs, i) -> rs.getLong("n") == 0
                        ? Optional.<Latency>empty()
                        : Optional.of(new Latency(round3(rs.getDouble("median_s")), round3(rs.getDouble("max_s")))))
                .get(0);
    }

    private static double round3(double seconds) {
        return Math.round(seconds * 1000.0) / 1000.0;
    }

    private JsonNode parse(String json) {
        if (json == null) {
            return null;
        }
        try {
            return mapper.readTree(json);
        } catch (IOException e) {
            return null;
        }
    }
}
