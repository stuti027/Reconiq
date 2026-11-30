package com.reconiq.reporting.investigations;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reconiq.reporting.common.Available;
import com.reconiq.reporting.common.PageParams;
import com.reconiq.reporting.common.PageResult;
import com.reconiq.reporting.common.UnavailableReason;

/** Read-only queries for contract 3.1-3.4.

The intake table can exist before the worker adds result, finished_at and the other lifecycle columns.
Those columns are read only when information_schema says they are there. Missing ones become empty
lists, nulls, or NO_DATA_YET. A missing table is still an error, not a fake zero.
*/
@Repository
public class InvestigationRepository {

    private static final String BY_STAGE = """
            SELECT status AS key, count(*)::bigint AS count
            FROM investigation.cases
            GROUP BY status
            ORDER BY count(*) DESC, status
            """;

    private static final String BY_RESULT = """
            SELECT result->>'status' AS key, count(*)::bigint AS count
            FROM investigation.cases
            WHERE result IS NOT NULL
            GROUP BY 1
            ORDER BY count(*) DESC, 1
            """;

    private static final String FAILURES_BY_REASON = """
            SELECT failure_reason AS key, count(*)::bigint AS count
            FROM investigation.cases
            WHERE result->>'status' = 'FAILED'
            GROUP BY failure_reason
            ORDER BY count(*) DESC, failure_reason
            """;

    private static final String END_TO_END = """
            SELECT count(*)::bigint AS finished,
                   round(percentile_cont(0.5) WITHIN GROUP (
                       ORDER BY extract(epoch FROM (finished_at - received_at))))::bigint AS median_seconds,
                   round(max(extract(epoch FROM (finished_at - received_at))))::bigint AS max_seconds
            FROM investigation.cases
            WHERE finished_at IS NOT NULL
            """;

    private static final String PAST_CASES = "SELECT count(*) FROM investigation.past_cases";

    private static final String PHASE_6 = """
            SELECT count(*) FROM investigation.cases WHERE source_phase = 'PHASE_6'
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public InvestigationRepository(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbc);
        this.mapper = mapper;
    }

    public InvestigationStats stats() {
        Set<String> columns = caseColumns();
        Available<EndToEnd> endToEnd = columns.contains("finished_at")
                ? endToEnd()
                : Available.unavailable(UnavailableReason.NO_DATA_YET);
        return new InvestigationStats(
                counts(BY_STAGE),
                columns.contains("result") ? counts(BY_RESULT) : List.of(),
                columns.contains("result") && columns.contains("failure_reason")
                        ? counts(FAILURES_BY_REASON)
                        : List.of(),
                endToEnd,
                jdbc.queryForObject(PAST_CASES, new MapSqlParameterSource(), Long.class));
    }

    public PageResult<InvestigationListItem> list(String status, String result, String sourcePhase, PageParams page) {
        Set<String> columns = caseColumns();
        if (result != null && !columns.contains("result")) {
            return new PageResult<>(List.of(), page.page(), page.size(), 0);
        }
        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = filters(status, result, sourcePhase, params);
        params.addValue("size", page.size());
        params.addValue("offset", page.offset());
        List<InvestigationListItem> items = jdbc.query(
                listSql(columns) + where + " ORDER BY received_at DESC, case_id LIMIT :size OFFSET :offset",
                params,
                (rs, row) -> new InvestigationListItem(
                        rs.getString("case_id"),
                        rs.getString("source_phase"),
                        rs.getString("status"),
                        rs.getString("result_status"),
                        rs.getObject("attempts", Integer.class),
                        instant(rs, "received_at"),
                        instant(rs, "finished_at"),
                        instant(rs, "delivered_at")));
        Long total = jdbc.queryForObject(
                "SELECT count(*) FROM investigation.cases" + where, params, Long.class);
        return new PageResult<>(items, page.page(), page.size(), total == null ? 0 : total);
    }

    public Optional<InvestigationDetail> find(String caseId) {
        List<InvestigationDetail> rows = jdbc.query(
                detailSql(caseColumns()), new MapSqlParameterSource("caseId", caseId), (rs, row) -> toDetail(rs));
        return rows.stream().findFirst();
    }

    public long countFromAnomalies() {
        Long count = jdbc.queryForObject(PHASE_6, new MapSqlParameterSource(), Long.class);
        return count == null ? 0 : count;
    }

    /** Columns of investigation.cases. Read-only, and checked each call so a later migration is picked up. */
    private Set<String> caseColumns() {
        List<String> names = jdbc.getJdbcOperations().query(
                """
                SELECT column_name FROM information_schema.columns
                WHERE table_schema = 'investigation' AND table_name = 'cases'
                """,
                (rs, row) -> rs.getString("column_name"));
        return Set.copyOf(names);
    }

    private Available<EndToEnd> endToEnd() {
        DurationRow duration = jdbc.queryForObject(END_TO_END, new MapSqlParameterSource(), (rs, row) -> {
            long finished = rs.getLong("finished");
            if (finished == 0) {
                return new DurationRow(0, null, null);
            }
            return new DurationRow(finished, rs.getLong("median_seconds"), rs.getLong("max_seconds"));
        });
        if (duration == null || duration.finished() == 0) {
            return Available.unavailable(UnavailableReason.NO_DATA_YET);
        }
        return Available.of(new EndToEnd(duration.medianSeconds(), duration.maxSeconds()));
    }

    /** Selects result and timestamp columns only when this database has them. */
    static String listSql(Set<String> columns) {
        String resultStatus = columns.contains("result") ? "result->>'status'" : "NULL::text";
        String attempts = columns.contains("result")
                ? "CASE WHEN result IS NULL THEN NULL ELSE (result->>'attempts')::int END"
                : "NULL::int";
        String finished = columns.contains("finished_at") ? "finished_at" : "NULL::timestamptz";
        String delivered = columns.contains("delivered_at") ? "delivered_at" : "NULL::timestamptz";
        return """
                SELECT case_id, source_phase, status,
                       %s AS result_status,
                       %s AS attempts,
                       received_at, %s AS finished_at, %s AS delivered_at
                FROM investigation.cases
                """.formatted(resultStatus, attempts, finished, delivered);
    }

    /** Same rule as listSql. deliveryAttempts is 0 until that column exists. */
    static String detailSql(Set<String> columns) {
        String result = columns.contains("result") ? "result::text" : "NULL::text";
        String finished = columns.contains("finished_at") ? "finished_at" : "NULL::timestamptz";
        String delivered = columns.contains("delivered_at") ? "delivered_at" : "NULL::timestamptz";
        String deliveryAttempts = columns.contains("delivery_attempts") ? "delivery_attempts" : "0";
        String lastError = columns.contains("last_error") ? "last_error" : "NULL::text";
        return """
                SELECT case_id, source_phase, transaction_ids::text AS transaction_ids, status,
                       %s AS result, received_at, %s AS finished_at, %s AS delivered_at,
                       %s AS delivery_attempts, %s AS last_error
                FROM investigation.cases
                WHERE case_id = :caseId
                """.formatted(result, finished, delivered, deliveryAttempts, lastError);
    }

    private List<CountGroup> counts(String sql) {
        return jdbc.query(sql, (rs, row) -> new CountGroup(rs.getString("key"), rs.getLong("count")));
    }

    private static String filters(String status, String result, String sourcePhase, MapSqlParameterSource params) {
        StringBuilder where = new StringBuilder();
        if (status != null) {
            where.append(" AND status = :status");
            params.addValue("status", status);
        }
        if (result != null) {
            where.append(" AND result->>'status' = :result");
            params.addValue("result", result);
        }
        if (sourcePhase != null) {
            where.append(" AND source_phase = :sourcePhase");
            params.addValue("sourcePhase", sourcePhase);
        }
        if (where.isEmpty()) {
            return "";
        }
        return " WHERE" + where.substring(" AND".length());
    }

    private InvestigationDetail toDetail(ResultSet rs) throws SQLException {
        return new InvestigationDetail(
                rs.getString("case_id"),
                rs.getString("source_phase"),
                strings(rs.getString("transaction_ids")),
                rs.getString("status"),
                storedResult(rs.getString("result")),
                instant(rs, "received_at"),
                instant(rs, "finished_at"),
                instant(rs, "delivered_at"),
                rs.getInt("delivery_attempts"),
                rs.getString("last_error"));
    }

    private StoredResult storedResult(String json) {
        if (json == null) {
            return null;
        }
        try {
            JsonNode node = mapper.readTree(json);
            return new StoredResult(
                    requiredText(node, "status"),
                    nullableText(node, "root_cause"),
                    evidence(node, "cited_evidence"),
                    evidence(node, "examined_evidence"),
                    nullableText(node, "failure_reason"),
                    requiredInt(node, "attempts"),
                    requiredText(node, "model"),
                    Instant.parse(requiredText(node, "investigated_at")));
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("investigation result JSON could not be read", e);
        }
    }

    private List<String> strings(String json) {
        try {
            JsonNode node = mapper.readTree(json);
            if (node == null || !node.isArray()) {
                throw new IllegalStateException("transaction_ids must be a JSON array");
            }
            List<String> ids = new ArrayList<>();
            for (JsonNode item : node) {
                if (!item.isTextual()) {
                    throw new IllegalStateException("transaction_ids must be strings");
                }
                ids.add(item.asText());
            }
            return ids;
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("transaction_ids JSON could not be read", e);
        }
    }

    private static List<EvidenceView> evidence(JsonNode result, String field) {
        JsonNode array = result.get(field);
        if (array == null || !array.isArray()) {
            throw new IllegalStateException("result is missing " + field);
        }
        List<EvidenceView> items = new ArrayList<>();
        for (JsonNode item : array) {
            if (item.get("kind") == null || item.get("ref_id") == null || !item.get("kind").isTextual()
                    || !item.get("ref_id").isTextual()) {
                throw new IllegalStateException(field + " entries must have kind and ref_id");
            }
            items.add(new EvidenceView(item.get("kind").asText(), item.get("ref_id").asText()));
        }
        return items;
    }

    private static String requiredText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual()) {
            throw new IllegalStateException("result is missing " + field);
        }
        return value.asText();
    }

    private static String nullableText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new IllegalStateException("result field " + field + " must be text or null");
        }
        return value.asText();
    }

    private static int requiredInt(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isIntegralNumber()) {
            throw new IllegalStateException("result is missing " + field);
        }
        return value.intValue();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private record DurationRow(long finished, Long medianSeconds, Long maxSeconds) {
    }
}
