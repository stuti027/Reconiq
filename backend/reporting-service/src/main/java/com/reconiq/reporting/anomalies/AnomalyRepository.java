package com.reconiq.reporting.anomalies;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reconiq.reporting.anomalies.AnomalyDtos.AnomalyResult;
import com.reconiq.reporting.anomalies.AnomalyDtos.AnomalyRow;
import com.reconiq.reporting.anomalies.AnomalyDtos.LinkedCase;
import com.reconiq.reporting.anomalies.AnomalyDtos.ScoreBucket;
import com.reconiq.reporting.anomalies.AnomalyDtos.Totals;
import com.reconiq.reporting.common.KeyCount;
import com.reconiq.reporting.common.Money;
import com.reconiq.reporting.common.PageParams;
import com.reconiq.reporting.common.SqlWhere;

/**
 * SQL on Phase 6's anomaly_detection.anomaly_results. Callers check the table exists.
 *
 * Phase 6 adds a new row each time a transaction is scored, so counting rows would count some transactions twice.
 * Everything except the history of one event reads the latest row per event.
 */
@Repository
public class AnomalyRepository {

    static final int BUCKETS = 10;

    private static final String LATEST = """
            (SELECT DISTINCT ON (event_id) *
             FROM anomaly_detection.anomaly_results
             ORDER BY event_id, created_at DESC, anomaly_id DESC) a
            """;

    private static final String LATEST_WITH_TRANSACTION =
            LATEST + " JOIN normalization.canonical_transactions c ON c.event_id = a.event_id";

    private static final String ROW_COLUMNS = """
            SELECT c.event_id, c.transaction_id, c.source, c.merchant_id, c.amount_value, c.amount_currency,
                   c.event_timestamp, a.anomaly_score, a.pattern_score, a.is_anomaly,
                   a.pattern_codes::text AS pattern_codes, a.created_at
            FROM""";

    private final NamedParameterJdbcTemplate named;
    private final ObjectMapper mapper;

    public AnomalyRepository(NamedParameterJdbcTemplate named, ObjectMapper mapper) {
        this.named = named;
        this.mapper = mapper;
    }

    /** pattern_score counts the rules that fired, so above 0 means at least one did. */
    public Totals totals() {
        return named.queryForObject("""
                SELECT count(*) AS scored,
                       count(*) FILTER (WHERE a.is_anomaly) AS flagged,
                       count(*) FILTER (WHERE a.is_anomaly AND a.pattern_score > 0) AS by_pattern,
                       max(a.created_at) AS last_scored
                FROM""" + " " + LATEST,
                new MapSqlParameterSource(),
                (rs, i) -> new Totals(rs.getLong("scored"), rs.getLong("flagged"), rs.getLong("by_pattern"),
                        instant(rs, "last_scored")));
    }

    /**
     * Ten equal buckets from 0 to 1, empty ones included. Rows without a model score are left out explicitly:
     * least() ignores NULL, so without the check they would land in the last bucket.
     */
    public List<ScoreBucket> scoreDistribution() {
        return named.query("""
                SELECT b.n, count(a.event_id) FILTER (WHERE a.is_anomaly) AS flagged,
                       count(a.event_id) FILTER (WHERE NOT a.is_anomaly) AS not_flagged
                FROM generate_series(0, :buckets - 1) AS b(n)
                LEFT JOIN""" + " " + LATEST + """
                  ON a.anomaly_score IS NOT NULL
                 AND least(floor(a.anomaly_score::numeric * :buckets), :buckets - 1) = b.n
                GROUP BY b.n
                ORDER BY b.n
                """,
                new MapSqlParameterSource("buckets", BUCKETS),
                (rs, i) -> new ScoreBucket(rs.getInt("n") / (double) BUCKETS, (rs.getInt("n") + 1) / (double) BUCKETS,
                        rs.getLong("flagged"), rs.getLong("not_flagged")));
    }

    /** Pattern codes on flagged transactions. One transaction can carry several, so these don't add up to flagged. */
    public List<KeyCount> flaggedByPattern() {
        return grouped("SELECT p.code AS k, count(*) AS n FROM " + LATEST
                + " CROSS JOIN LATERAL jsonb_array_elements_text(a.pattern_codes) AS p(code)"
                + " WHERE a.is_anomaly GROUP BY 1 ORDER BY n DESC, k", new MapSqlParameterSource());
    }

    public List<KeyCount> flaggedByMerchant(int limit) {
        return grouped("SELECT c.merchant_id AS k, count(*) AS n FROM " + LATEST_WITH_TRANSACTION
                + " WHERE a.is_anomaly AND c.merchant_id IS NOT NULL GROUP BY 1 ORDER BY n DESC, k LIMIT :limit",
                new MapSqlParameterSource("limit", limit));
    }

    public long count(SqlWhere where) {
        Long n = named.queryForObject("SELECT count(*) FROM " + LATEST_WITH_TRANSACTION + where.sql(), where.params(),
                Long.class);
        return n == null ? 0 : n;
    }

    /** Newest first; event_id breaks ties so paging is stable. */
    public List<AnomalyRow> page(SqlWhere where, PageParams page) {
        MapSqlParameterSource params = new MapSqlParameterSource(where.params().getValues())
                .addValue("limit", page.size()).addValue("offset", page.offset());
        return named.query(ROW_COLUMNS + " " + LATEST_WITH_TRANSACTION + where.sql()
                + " ORDER BY a.created_at DESC, a.event_id LIMIT :limit OFFSET :offset", params, rowMapper());
    }

    public Optional<AnomalyRow> findLatest(String eventId) {
        return named.query(ROW_COLUMNS + " " + LATEST_WITH_TRANSACTION + " WHERE a.event_id = :eventId",
                new MapSqlParameterSource("eventId", eventId), rowMapper()).stream().findFirst();
    }

    /** Every time this event was scored, newest first. */
    public List<AnomalyResult> history(String eventId) {
        return named.query("""
                SELECT anomaly_id, anomaly_score, pattern_score, is_anomaly, detection_method,
                       pattern_codes::text AS pattern_codes, model_version, created_at
                FROM anomaly_detection.anomaly_results
                WHERE event_id = :eventId
                ORDER BY created_at DESC, anomaly_id DESC
                """,
                new MapSqlParameterSource("eventId", eventId),
                (rs, i) -> new AnomalyResult(rs.getLong("anomaly_id"), nullableDouble(rs, "anomaly_score"),
                        nullableDouble(rs, "pattern_score"), rs.getBoolean("is_anomaly"),
                        rs.getString("detection_method"), codes(rs), rs.getString("model_version"),
                        instant(rs, "created_at")));
    }

    /** Phase 6 puts event ids in the case's transaction_ids. */
    public List<LinkedCase> casesFor(String eventId) {
        return named.query("""
                SELECT case_id, status, result ->> 'status' AS result_status
                FROM investigation.cases
                WHERE source_phase = 'PHASE_6' AND transaction_ids @> to_jsonb(CAST(:eventId AS text))
                ORDER BY received_at DESC, case_id
                """,
                new MapSqlParameterSource("eventId", eventId),
                (rs, i) -> new LinkedCase(rs.getString("case_id"), rs.getString("status"),
                        rs.getString("result_status")));
    }

    private List<KeyCount> grouped(String sql, MapSqlParameterSource params) {
        return named.query(sql, params, (rs, i) -> new KeyCount(rs.getString("k"), rs.getLong("n")));
    }

    private RowMapper<AnomalyRow> rowMapper() {
        return (rs, i) -> new AnomalyRow(rs.getString("event_id"), rs.getString("transaction_id"),
                rs.getString("source"), rs.getString("merchant_id"),
                Money.of(rs.getBigDecimal("amount_value"), rs.getString("amount_currency")),
                instant(rs, "event_timestamp"), nullableDouble(rs, "anomaly_score"),
                nullableDouble(rs, "pattern_score"), rs.getBoolean("is_anomaly"), codes(rs),
                instant(rs, "created_at"));
    }

    private List<String> codes(ResultSet rs) throws SQLException {
        try {
            return mapper.readValue(rs.getString("pattern_codes"), new TypeReference<ArrayList<String>>() {
            });
        } catch (JsonProcessingException e) {
            throw new SQLException("pattern_codes is not a list of text", e);
        }
    }

    private static Double nullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
