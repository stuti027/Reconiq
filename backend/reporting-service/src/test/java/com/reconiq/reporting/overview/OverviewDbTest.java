package com.reconiq.reporting.overview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.reconiq.reporting.DevDatabaseTest;

/**
 * Part 7.1.1 done-when: every number matches the same SQL run by hand. Fixed values come from the sample data
 * (197 events) and the 5 seeded cases; time-dependent values are compared with a hand-written query.
 */
@DevDatabaseTest
class OverviewDbTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper mapper;

    private Map<?, ?> getJson(String path) throws Exception {
        String body = mockMvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return mapper.readValue(body, Map.class);
    }

    private long handCount(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    @Test
    void overviewMatchesTheSampleDataAndSeededCases() throws Exception {
        Map<?, ?> o = getJson("/api/reporting/overview");

        assertThat(o.get("eventsIngested")).isEqualTo(197);
        assertThat(o.get("canonicalRows")).isEqualTo(197);
        assertThat(o.get("unmappedStatuses")).isEqualTo(0);
        assertThat(o.get("casesBySourcePhase")).isEqualTo(List.of(
                Map.of("key", "PHASE_3", "count", 4),
                Map.of("key", "PHASE_6", "count", 1)));
        assertThat(o.get("resultsByStatus")).isEqualTo(List.of(
                Map.of("key", "RESOLVED", "count", 2),
                Map.of("key", "FAILED", "count", 1),
                Map.of("key", "LOW_CONFIDENCE", "count", 1)));
        assertThat(o.get("agentResolutionRate")).isEqualTo(0.5);
        assertThat(o.get("transactionsPerDay")).isEqualTo(List.of(
                Map.of("day", "2026-08-20", "count", 141),
                Map.of("day", "2026-08-21", "count", 19),
                Map.of("day", "2026-08-22", "count", 13),
                Map.of("day", "2026-08-23", "count", 24)));
        assertThat(o.get("matchRate")).isEqualTo(Map.of("available", false, "reason", "PHASE3_RESULTS_NOT_STORED"));
        assertThat(o.get("closedCases")).isEqualTo(Map.of("available", false, "reason", "PHASE5_NOT_PERSISTED"));
    }

    @Test
    void timeDependentValuesMatchHandQueries() throws Exception {
        Map<?, ?> o = getJson("/api/reporting/overview");

        Map<?, ?> backlog = (Map<?, ?>) o.get("deliveryBacklog");
        assertThat(backlog.get("count")).isEqualTo(1);
        long handAge = handCount("SELECT floor(extract(epoch FROM now() - min(finished_at)))::bigint "
                + "FROM investigation.cases WHERE status = 'AWAITING_DELIVERY'");
        assertThat(((Number) backlog.get("oldestAgeSeconds")).longValue()).isBetween(handAge - 5, handAge);
        assertThat(handAge).isGreaterThanOrEqualTo(1800);

        long handFailed = handCount("SELECT count(*) FROM investigation.cases "
                + "WHERE result->>'status' = 'FAILED' AND finished_at > now() - interval '24 hours'");
        assertThat(((Number) o.get("failedLast24h")).longValue()).isEqualTo(handFailed);
    }

    @Test
    void funnelMatchesTheSampleDataAndSeededCases() throws Exception {
        Map<?, ?> f = getJson("/api/reporting/funnel");

        List<?> stages = (List<?>) f.get("stages");
        assertThat(OverviewServiceTest.field(stages, "count")).isEqualTo(List.of(
                197, 197, Map.of("available", false, "reason", "PHASE3_RESULTS_NOT_STORED"),
                5, 2, Map.of("available", false, "reason", "PHASE5_NOT_PERSISTED")));
    }
}
