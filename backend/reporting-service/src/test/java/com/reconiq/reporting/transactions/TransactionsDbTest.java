package com.reconiq.reporting.transactions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.reconiq.reporting.DevDatabaseTest;

/**
 * Part 7.2.1 done-when: filters combine correctly, paging totals are right, and the detail for evt_gw_curr_001
 * shows USD 100.00 and its raw payload. Expected values were run by hand in psql on the dev database.
 */
@DevDatabaseTest
class TransactionsDbTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper mapper;

    private Map<?, ?> getJson(String path) throws Exception {
        String body = mockMvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return mapper.readValue(body, Map.class);
    }

    @Test
    void statsMatchTheSampleData() throws Exception {
        Map<?, ?> s = getJson("/api/reporting/transactions/stats");

        assertThat(s.get("bySource")).isEqualTo(List.of(
                Map.of("key", "PAYMENT_GATEWAY", "count", 106), Map.of("key", "BANK", "count", 91)));
        assertThat(s.get("byCanonicalStatus")).isEqualTo(List.of(
                Map.of("key", "COMPLETED", "count", 196), Map.of("key", "FAILED", "count", 1)));
        assertThat(s.get("amountByCurrency")).isEqualTo(List.of(
                Map.of("currency", "INR", "count", 195, "total", Map.of("value", "1318161.98", "currency", "INR")),
                Map.of("currency", "USD", "count", 1, "total", Map.of("value", "100.00", "currency", "USD"))));
        assertThat(s.get("withoutAmount")).isEqualTo(1);
        List<?> top = (List<?>) s.get("topMerchants");
        assertThat(top).hasSize(10);
        assertThat(top.get(0)).isEqualTo(Map.of("key", "MER002", "count", 24));
        assertThat(top.get(9)).isEqualTo(Map.of("key", "MER010", "count", 4));
        assertThat(s.get("normalizationLatency")).isEqualTo(Map.of("medianSeconds", 2.0, "maxSeconds", 4.0));
    }

    @Test
    void filtersCombineInTheListAndTheStats() throws Exception {
        // BANK + INR + 20 Aug in IST (19 Aug 18:30 UTC to 20 Aug 18:30 UTC): 70 by hand.
        String filter = "source=bank&currency=INR&from=2026-08-19T18:30:00Z&to=2026-08-20T18:30:00Z";
        Map<?, ?> page = getJson("/api/reporting/transactions?" + filter);
        assertThat(page.get("total")).isEqualTo(70);
        assertThat((List<?>) page.get("items")).hasSize(25);

        Map<?, ?> stats = getJson("/api/reporting/transactions/stats?" + filter);
        assertThat(stats.get("bySource")).isEqualTo(List.of(Map.of("key", "BANK", "count", 70)));

        assertThat(getJson("/api/reporting/transactions?q=curr").get("total")).isEqualTo(2);
        assertThat(getJson("/api/reporting/transactions?merchant=MER003").get("total")).isEqualTo(24);
        assertThat(getJson("/api/reporting/transactions?status=failed").get("total")).isEqualTo(1);
    }

    @Test
    void pagingTotalsAreRight() throws Exception {
        Map<?, ?> last = getJson("/api/reporting/transactions?page=7&size=25");
        assertThat(last.get("total")).isEqualTo(197);
        assertThat(last.get("page")).isEqualTo(7);
        assertThat((List<?>) last.get("items")).hasSize(22); // 197 - 7 * 25
        assertThat((List<?>) getJson("/api/reporting/transactions?page=8&size=25").get("items")).isEmpty();
    }

    @Test
    void sortingByAmountNeverMixesCurrencies() throws Exception {
        // INR rows first (alphabetical), smallest amount first; the one USD row after all 195 INR rows.
        Map<?, ?> asc = getJson("/api/reporting/transactions?sort=amount,asc&size=100&page=1");
        List<?> items = (List<?>) asc.get("items");
        Map<?, ?> usd = (Map<?, ?>) items.get(95); // rows 100..199 overall: 195 INR rows end at index 94 here
        assertThat(usd.get("eventId")).isEqualTo("evt_gw_curr_001");
        assertThat(((Map<?, ?>) items.get(94)).get("amount")).extracting(m -> ((Map<?, ?>) m).get("currency")).isEqualTo("INR");
    }

    @Test
    void sortingByAmountPutsTheRowWithoutAmountLast() throws Exception {
        Map<?, ?> asc = getJson("/api/reporting/transactions?sort=amount,asc&size=100&page=1");
        List<?> items = (List<?>) asc.get("items");
        Map<?, ?> lastRow = (Map<?, ?>) items.get(items.size() - 1);
        assertThat(lastRow.get("eventId")).isEqualTo("evt_bank_miss_001");
        assertThat(lastRow.get("amount")).isNull();
    }

    @Test
    void detailShowsTheCanonicalRowAndTheRawPayload() throws Exception {
        Map<?, ?> d = getJson("/api/reporting/transactions/evt_gw_curr_001");

        Map<?, ?> canonical = (Map<?, ?>) d.get("canonical");
        assertThat(canonical.get("amount")).isEqualTo(Map.of("value", "100.00", "currency", "USD"));
        assertThat(canonical.get("transactionId")).isEqualTo("TXN-CURR-001");
        assertThat(canonical.get("referenceKey")).isEqualTo("REFCURR001");
        assertThat(canonical.get("eventTimestamp")).isEqualTo("2026-08-23T05:00:00Z");

        Map<?, ?> raw = (Map<?, ?>) d.get("raw");
        assertThat(raw.get("eventType")).isEqualTo("transaction.created");
        Map<?, ?> payload = (Map<?, ?>) raw.get("rawPayload");
        assertThat(payload.get("event_id")).isEqualTo("evt_gw_curr_001");

        assertThat((List<?>) d.get("matchResults")).hasSize(1);
        assertThat((Map<?, ?>) ((List<?>) d.get("matchResults")).get(0))
                .extracting("status", "strategy", "gatewayEventId", "bankEventId")
                .containsExactly("UNMATCHED", "CURRENCY", "evt_gw_curr_001", "evt_bank_curr_001");
    }

    @Test
    void matchResultsUseTheLatestResultPerTransaction() throws Exception {
        Map<?, ?> s = getJson("/api/reporting/reconciliation/summary");

        assertThat(s.get("transactions")).isEqualTo(197);
        assertThat(s.get("withResult")).isEqualTo(25);
        assertThat(s.get("matchRate")).isEqualTo(0.0812); // (14 + 2) / 197
        assertThat(s.get("byStatus")).isEqualTo(List.of(
                Map.of("key", "MATCHED", "count", 14), Map.of("key", "UNMATCHED", "count", 7),
                Map.of("key", "DUPLICATE", "count", 2), Map.of("key", "MATCHED_WITH_DIFFERENCE", "count", 2)));
        assertThat(s.get("byStrategy")).isEqualTo(List.of(
                Map.of("key", "MANY_TO_1", "count", 4), Map.of("key", "1_TO_MANY", "count", 3),
                Map.of("key", "EXACT", "count", 3), Map.of("key", "FUZZY", "count", 2),
                Map.of("key", "PARTIAL_AMOUNT", "count", 2), Map.of("key", "TIME_WINDOW", "count", 2)));
    }

    @Test
    void theMatchFilterAndTheRowsAgree() throws Exception {
        for (Map.Entry<String, Integer> e : Map.of("MATCHED", 14, "UNMATCHED", 7, "DUPLICATE", 2).entrySet()) {
            Map<?, ?> page = getJson("/api/reporting/transactions?match=" + e.getKey());
            assertThat(page.get("total")).as(e.getKey()).isEqualTo(e.getValue());
            assertThat((List<?>) page.get("items"))
                    .allSatisfy(row -> assertThat(((Map<?, ?>) row).get("matchStatus")).isEqualTo(e.getKey()));
        }
        // An old failed attempt is still stored for this event; its latest result is the match.
        Map<?, ?> time = getJson("/api/reporting/transactions?q=evt_gw_time_001");
        assertThat(((Map<?, ?>) ((List<?>) time.get("items")).get(0)).get("matchStatus")).isEqualTo("MATCHED");
        Map<?, ?> stats = getJson("/api/reporting/transactions/stats?match=MATCHED");
        assertThat(stats.get("bySource")).isEqualTo(List.of(
                Map.of("key", "BANK", "count", 7), Map.of("key", "PAYMENT_GATEWAY", "count", 7)));
    }

    @Test
    void errorsFollowTheContract() throws Exception {
        mockMvc.perform(get("/api/reporting/transactions/evt_does_not_exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("No transaction with event_id evt_does_not_exist"));
        mockMvc.perform(get("/api/reporting/transactions?sort=amount_value"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/reporting/transactions?from=yesterday"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid value for parameter: from"));
        mockMvc.perform(get("/api/reporting/transactions?size=101"))
                .andExpect(status().isBadRequest());
    }
}
