package com.reconiq.reporting.matching;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.reconiq.reporting.common.KeyCount;
import com.reconiq.reporting.matching.MatchDtos.MatchResult;

/**
 * SQL on Phase 3's reconciliation.match_results. Callers check the table exists.
 *
 * One transaction can have several rows: it is often stored as UNMATCHED before its counterpart arrives, and a
 * split settlement gives one row per pair. So every count here uses the latest result per transaction.
 */
@Repository
public class MatchResultsRepository {

    /** One row per (event, result): a stored pair counts for its gateway event and for its bank event. */
    private static final String SIDES = """
            SELECT gateway_event_id AS event_id, match_id, status, match_strategy, matched_at
            FROM reconciliation.match_results WHERE gateway_event_id IS NOT NULL
            UNION ALL
            SELECT bank_event_id, match_id, status, match_strategy, matched_at
            FROM reconciliation.match_results WHERE bank_event_id IS NOT NULL
            """;

    /** match_id breaks ties: rows saved in one database transaction share the same matched_at. */
    public static final String LATEST = "SELECT DISTINCT ON (s.event_id) s.event_id, s.status, s.match_strategy FROM ("
            + SIDES + ") s ORDER BY s.event_id, s.matched_at DESC, s.match_id DESC";

    static final String MATCHED = "('MATCHED', 'MATCHED_WITH_DIFFERENCE')";

    private final NamedParameterJdbcTemplate named;

    public MatchResultsRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    public List<KeyCount> countByStatus() {
        return grouped("SELECT l.status AS k, count(*) AS n FROM (" + LATEST + ") l GROUP BY 1 ORDER BY n DESC, k");
    }

    /** Matched transactions only, by the strategy that matched them. */
    public List<KeyCount> countMatchedByStrategy() {
        return grouped("SELECT l.match_strategy AS k, count(*) AS n FROM (" + LATEST + ") l WHERE l.status IN "
                + MATCHED + " GROUP BY 1 ORDER BY n DESC, k");
    }

    /** Latest status of each given event. Events without a result are left out of the map. */
    public Map<String, String> latestStatus(Collection<String> eventIds) {
        Map<String, String> statuses = new HashMap<>();
        if (eventIds.isEmpty()) {
            return statuses;
        }
        named.query("SELECT l.event_id, l.status FROM (" + LATEST + ") l WHERE l.event_id IN (:ids)",
                new MapSqlParameterSource("ids", eventIds),
                rs -> {
                    statuses.put(rs.getString("event_id"), rs.getString("status"));
                });
        return statuses;
    }

    /** Every stored result of one event, newest first. */
    public List<MatchResult> forEvent(String eventId) {
        return named.query("""
                SELECT status, match_strategy, gateway_event_id, bank_event_id, matched_at
                FROM reconciliation.match_results
                WHERE gateway_event_id = :eventId OR bank_event_id = :eventId
                ORDER BY matched_at DESC, match_id DESC
                """,
                new MapSqlParameterSource("eventId", eventId),
                (rs, i) -> new MatchResult(
                        rs.getString("status"),
                        rs.getString("match_strategy"),
                        rs.getString("gateway_event_id"),
                        rs.getString("bank_event_id"),
                        rs.getObject("matched_at", OffsetDateTime.class).toInstant()));
    }

    private List<KeyCount> grouped(String sql) {
        return named.query(sql, (rs, i) -> new KeyCount(rs.getString("k"), rs.getLong("n")));
    }
}
