package com.reconiq.reporting.review;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** How many cases were auto-resolved, approved and rejected, read from Phase 5's stored workflow history. */
@RestController
public class ReviewCountsController {

    private final JdbcTemplate jdbc;

    public ReviewCountsController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/api/reporting/review/counts")
    public Map<String, Long> counts() {
        Map<String, Long> counts = new LinkedHashMap<>();
        counts.put("autoResolved", 0L);
        counts.put("approved", 0L);
        counts.put("rejected", 0L);
        // From the history, because an approved case moves on to CLOSED.
        jdbc.query("""
                SELECT to_state, count(DISTINCT case_id) AS n FROM resolution.workflow_history
                WHERE to_state IN ('AUTO_RESOLVED', 'APPROVED', 'REJECTED') GROUP BY to_state
                """, rs -> {
            String key = "AUTO_RESOLVED".equals(rs.getString("to_state")) ? "autoResolved" : rs.getString("to_state").toLowerCase();
            counts.put(key, rs.getLong("n"));
        });
        return counts;
    }
}
