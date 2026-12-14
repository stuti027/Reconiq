package com.reconiq.reporting.investigations;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.reconiq.reporting.common.ApiExceptionHandler;
import com.reconiq.reporting.security.ReportingSecurityConfiguration;

@WebMvcTest(AnomaliesController.class)
@Import({ApiExceptionHandler.class, ReportingSecurityConfiguration.class})
class AnomaliesControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private InvestigationRepository investigations;

    @Test
    void noPhase6CasesStillMarksAnomaliesUnavailable() throws Exception {
        when(investigations.countFromAnomalies()).thenReturn(0L);

        mockMvc.perform(get("/api/reporting/anomalies/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.casesFromAnomalies").value(0))
                .andExpect(jsonPath("$.anomalies.available").value(false))
                .andExpect(jsonPath("$.anomalies.reason").value("PHASE6_NOT_BUILT"));
    }

    @Test
    void phase6CasesDoNotMakeAnomalyDataAvailable() throws Exception {
        when(investigations.countFromAnomalies()).thenReturn(3L);

        mockMvc.perform(get("/api/reporting/anomalies/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.casesFromAnomalies").value(3))
                .andExpect(jsonPath("$.anomalies.available").value(false))
                .andExpect(jsonPath("$.anomalies.reason").value("PHASE6_NOT_BUILT"));
    }
}
