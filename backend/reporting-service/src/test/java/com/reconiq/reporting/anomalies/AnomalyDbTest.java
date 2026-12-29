package com.reconiq.reporting.anomalies;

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
import com.reconiq.reporting.common.SourceTables;

/** Fixed values come from dev/06-seed-matching-anomalies.sql: 20 results for 19 events. */
@DevDatabaseTest
class AnomalyDbTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper mapper;
    @Autowired
    private SourceTables tables;
    @Autowired
    private JdbcTemplate jdbc;

    private Map<?, ?> getJson(String path) throws Exception {
        String body = mockMvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return mapper.readValue(body, Map.class);
    }

    @Test
    void theSummaryCountsEachTransactionOnceByItsLatestResult() throws Exception {
        Map<?, ?> body = getJson("/api/reporting/anomalies/stats");
        assertThat(body.get("casesFromAnomalies")).isEqualTo(1);

        Map<?, ?> a = (Map<?, ?>) body.get("anomalies");
        assertThat(a.get("scored")).isEqualTo(19);
        assertThat(a.get("flagged")).isEqualTo(11);
        assertThat(a.get("anomalyRate")).isEqualTo(0.5789);
        assertThat(a.get("flaggedByPattern")).isEqualTo(9);
        assertThat(a.get("flaggedByScoreOnly")).isEqualTo(2);
        // Only codes on flagged transactions; one of them also carries a context-only code.
        assertThat(a.get("byPattern")).isEqualTo(List.of(
                Map.of("key", "HIGH_TRANSACTION_VELOCITY", "count", 5),
                Map.of("key", "HIGH_TRANSACTION_AMOUNT", "count", 4),
                Map.of("key", "DBSCAN_NOISE", "count", 3),
                Map.of("key", "UNUSUAL_AMOUNT", "count", 3),
                Map.of("key", "DESTINATION_HIGH_VELOCITY", "count", 1)));
        assertThat(a.get("topMerchants")).isEqualTo(List.of(
                Map.of("key", "MER009", "count", 6), Map.of("key", "MER010", "count", 4),
                Map.of("key", "MER001", "count", 1)));
    }

    @Test
    void scoreBucketsHoldEveryScoredRowAndPutTheEdgesInTheRightPlace() throws Exception {
        Map<?, ?> a = (Map<?, ?>) getJson("/api/reporting/anomalies/stats").get("anomalies");
        List<?> buckets = (List<?>) a.get("scoreDistribution");

        assertThat(buckets).extracting(b -> ((Map<?, ?>) b).get("flagged"))
                .isEqualTo(List.of(0, 0, 0, 0, 0, 1, 3, 4, 1, 2)); // 0.70 is in 0.7-0.8, 1.00 in the last one
        assertThat(buckets).extracting(b -> ((Map<?, ?>) b).get("notFlagged"))
                .isEqualTo(List.of(1, 3, 1, 1, 1, 0, 0, 0, 0, 0)); // the row without a model score is left out
    }

    @Test
    void theListFiltersAndPages() throws Exception {
        assertThat(getJson("/api/reporting/anomalies").get("total")).isEqualTo(19);
        assertThat(getJson("/api/reporting/anomalies?flagged=true").get("total")).isEqualTo(11);
        assertThat(getJson("/api/reporting/anomalies?pattern=dbscan_noise").get("total")).isEqualTo(3);
        assertThat(getJson("/api/reporting/anomalies?flagged=true&q=mer010").get("total")).isEqualTo(4);
        assertThat(getJson("/api/reporting/anomalies?q=%25").get("total")).isEqualTo(0);

        Map<?, ?> last = getJson("/api/reporting/anomalies?page=1&size=10");
        assertThat((List<?>) last.get("items")).hasSize(9);

        Map<?, ?> noScore = (Map<?, ?>) ((List<?>) getJson("/api/reporting/anomalies?q=evt_gw_miss_001").get("items")).get(0);
        assertThat(noScore.get("anomalyScore")).isNull();
        assertThat(noScore.get("patternScore")).isEqualTo(0.0);
    }

    @Test
    void theDetailShowsEveryScoringAndTheLinkedCase() throws Exception {
        Map<?, ?> d = getJson("/api/reporting/anomalies/evt_anom_small_001");

        Map<?, ?> t = (Map<?, ?>) d.get("transaction");
        assertThat(t.get("amount")).isEqualTo(Map.of("value", "999.00", "currency", "INR"));
        assertThat(t.get("isAnomaly")).isEqualTo(true);
        assertThat((List<?>) d.get("results")).extracting(r -> ((Map<?, ?>) r).get("anomalyScore"))
                .isEqualTo(List.of(0.58, 0.31));
        assertThat(d.get("cases")).isEqualTo(List.of(
                Map.of("caseId", "seed-anom-001", "status", "DELIVERED", "resultStatus", "FAILED")));
    }

    /** A schema or table without a grant must read as "not ready", not fail the whole page. */
    @Test
    void aTableThisRoleMayNotReadCountsAsMissing() {
        String toastTable = jdbc.queryForObject("SELECT relname FROM pg_class t JOIN pg_namespace s "
                + "ON s.oid = t.relnamespace WHERE s.nspname = 'pg_toast' AND t.relkind = 't' LIMIT 1", String.class);
        assertThat(tables.exists("pg_toast." + toastTable)).isFalse();
        assertThat(tables.exists("pg_catalog.pg_authid")).isFalse();
        assertThat(tables.exists("nowhere.nothing")).isFalse();
        assertThat(tables.exists(SourceTables.ANOMALY_RESULTS)).isTrue();
    }
}
