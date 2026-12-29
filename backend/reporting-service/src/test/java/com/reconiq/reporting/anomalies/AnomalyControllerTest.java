package com.reconiq.reporting.anomalies;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.reconiq.reporting.anomalies.AnomalyDtos.Totals;
import com.reconiq.reporting.common.ApiExceptionHandler;
import com.reconiq.reporting.common.SourceTables;
import com.reconiq.reporting.investigations.InvestigationRepository;
import com.reconiq.reporting.security.ReportingSecurityConfiguration;

@WebMvcTest(AnomalyController.class)
@Import({ApiExceptionHandler.class, ReportingSecurityConfiguration.class, AnomalyService.class})
class AnomalyControllerTest {

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private AnomalyRepository repository;
    @MockitoBean
    private InvestigationRepository investigations;
    @MockitoBean
    private SourceTables tables;

    @Test
    void withoutPhase6sTableTheNumbersAreNotReadyAndTheListIs503() throws Exception {
        when(tables.exists(SourceTables.CANONICAL)).thenReturn(true);
        when(tables.exists(SourceTables.CASES)).thenReturn(true);
        when(investigations.countFromAnomalies()).thenReturn(3L);

        mockMvc.perform(get("/api/reporting/anomalies/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.casesFromAnomalies").value(3))
                .andExpect(jsonPath("$.anomalies.available").value(false))
                .andExpect(jsonPath("$.anomalies.reason").value("SOURCE_NOT_READY"));
        mockMvc.perform(get("/api/reporting/anomalies")).andExpect(status().isServiceUnavailable());
        mockMvc.perform(get("/api/reporting/anomalies/evt_1")).andExpect(status().isServiceUnavailable());
        verify(repository, never()).totals();
    }

    @Test
    void nothingScoredYetIsNoDataNotAZeroRate() throws Exception {
        when(tables.exists(anyString())).thenReturn(true);
        when(repository.totals()).thenReturn(new Totals(0, 0, 0, null));

        mockMvc.perform(get("/api/reporting/anomalies/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.anomalies.reason").value("NO_DATA_YET"));
    }

    @Test
    void theRateAndTheScoreOnlyCountComeFromTheTotals() throws Exception {
        when(tables.exists(anyString())).thenReturn(true);
        when(repository.totals()).thenReturn(new Totals(8, 3, 2, Instant.parse("2026-12-29T05:00:00Z")));
        when(repository.scoreDistribution()).thenReturn(List.of());
        when(repository.flaggedByPattern()).thenReturn(List.of());
        when(repository.flaggedByMerchant(anyInt())).thenReturn(List.of());

        mockMvc.perform(get("/api/reporting/anomalies/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.anomalies.anomalyRate").value(0.375))
                .andExpect(jsonPath("$.anomalies.flaggedByScoreOnly").value(1))
                .andExpect(jsonPath("$.anomalies.lastScoredAt").value("2026-12-29T05:00:00Z"));
    }

    @Test
    void badParametersAre400AndAnUnknownEventIs404() throws Exception {
        when(tables.exists(anyString())).thenReturn(true);

        mockMvc.perform(get("/api/reporting/anomalies?flagged=maybe")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/reporting/anomalies?size=101")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/reporting/anomalies").param("q", "x".repeat(101))).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/reporting/anomalies/evt_none")).andExpect(status().isNotFound());
        verify(repository, never()).page(any(), any());
    }

    @Test
    void filterValuesAreBoundNeverPastedIntoTheSql() {
        String hostile = "x' OR '1'='1";
        var where = AnomalyFilter.of(true, hostile, hostile).where();
        assertThat(where.sql()).doesNotContain("'1'");
        assertThat(where.params().getValue("q")).isEqualTo("x' or '1'='1");
        assertThat(AnomalyFilter.of(null, " ", null).where().sql()).isEmpty();
    }
}
