package com.reconiq.reporting.overview;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.reconiq.reporting.common.KeyCount;

/** SQL for Page 1 on Phase 2's and Phase 4's tables. Callers check that the table exists first. */
@Repository
public class OverviewRepository {

    /** Delivery backlog: cases whose result waits to be delivered to Phase 5. */
    public record Backlog(long count, Long oldestAgeSeconds) {
    }

    /** Results counted by status, for the resolution rate. */
    public record ResultTotals(long resolved, long lowConfidence, long failed) {
        public long total() {
            return resolved + lowConfidence + failed;
        }
    }

    private final JdbcTemplate jdbc;

    public OverviewRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ---- Phase 2: normalization.canonical_transactions

    public long countCanonical() {
        return count("SELECT count(*) FROM normalization.canonical_transactions");
    }

    public long countUnmappedStatuses() {
        return count("SELECT count(*) FROM normalization.canonical_transactions WHERE canonical_status = 'UNKNOWN'");
    }

    /** Business day in IST of event_timestamp (when the transaction happened), oldest first. */
    public List<DayCount> transactionsPerDay() {
        return jdbc.query("""
                SELECT (event_timestamp AT TIME ZONE 'Asia/Kolkata')::date AS day, count(*) AS n
                FROM normalization.canonical_transactions
                GROUP BY 1
                ORDER BY 1
                """,
                (rs, i) -> new DayCount(rs.getObject("day", java.time.LocalDate.class), rs.getLong("n")));
    }

    // ---- Phase 4: investigation.cases

    public long countCases() {
        return count("SELECT count(*) FROM investigation.cases");
    }

    public long countClosed() {
        return count("SELECT count(*) FROM resolution.cases WHERE state = 'CLOSED'");
    }

    public List<KeyCount> casesBySourcePhase() {
        return grouped("""
                SELECT source_phase AS k, count(*) AS n
                FROM investigation.cases
                GROUP BY 1
                ORDER BY n DESC, k
                """);
    }

    public List<KeyCount> resultsByStatus() {
        return grouped("""
                SELECT result ->> 'status' AS k, count(*) AS n
                FROM investigation.cases
                WHERE result IS NOT NULL
                GROUP BY 1
                ORDER BY n DESC, k
                """);
    }

    public ResultTotals resultTotals() {
        return jdbc.queryForObject("""
                SELECT count(*) FILTER (WHERE result ->> 'status' = 'RESOLVED')       AS resolved,
                       count(*) FILTER (WHERE result ->> 'status' = 'LOW_CONFIDENCE') AS low_confidence,
                       count(*) FILTER (WHERE result ->> 'status' = 'FAILED')         AS failed
                FROM investigation.cases
                WHERE result IS NOT NULL
                """,
                (rs, i) -> new ResultTotals(rs.getLong("resolved"), rs.getLong("low_confidence"), rs.getLong("failed")));
    }

    public Backlog deliveryBacklog() {
        return jdbc.queryForObject("""
                SELECT count(*) AS n,
                       floor(extract(epoch FROM now() - min(finished_at)))::bigint AS oldest_age
                FROM investigation.cases
                WHERE status = 'AWAITING_DELIVERY'
                """,
                (rs, i) -> {
                    long n = rs.getLong("n");
                    long age = rs.getLong("oldest_age");
                    Long oldest = (n == 0 || rs.wasNull()) ? null : age;
                    return new Backlog(n, oldest);
                });
    }

    public long countFailedLast24h() {
        return count("""
                SELECT count(*) FROM investigation.cases
                WHERE result ->> 'status' = 'FAILED' AND finished_at > now() - interval '24 hours'
                """);
    }

    private long count(String sql) {
        Long n = jdbc.queryForObject(sql, Long.class);
        return n == null ? 0 : n;
    }

    private List<KeyCount> grouped(String sql) {
        return jdbc.query(sql, (rs, i) -> new KeyCount(rs.getString("k"), rs.getLong("n")));
    }
}
