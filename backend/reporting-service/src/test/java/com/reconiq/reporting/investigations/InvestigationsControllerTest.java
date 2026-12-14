package com.reconiq.reporting.investigations;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.reconiq.reporting.common.ApiExceptionHandler;
import com.reconiq.reporting.security.ReportingSecurityConfiguration;
import com.reconiq.reporting.common.Available;
import com.reconiq.reporting.common.PageParams;
import com.reconiq.reporting.common.PageResult;
import com.reconiq.reporting.common.UnavailableReason;

@WebMvcTest(InvestigationsController.class)
@Import({ApiExceptionHandler.class, ReportingSecurityConfiguration.class})
class InvestigationsControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private InvestigationRepository investigations;

    @Test
    void statsReturnsGroupsAndEndToEndSeconds() throws Exception {
        when(investigations.stats()).thenReturn(new InvestigationStats(
                List.of(new CountGroup("DELIVERED", 2)),
                List.of(new CountGroup("RESOLVED", 2)),
                List.of(new CountGroup("POISON_CASE", 1)),
                Available.of(new EndToEnd(540, 610)),
                2));

        mockMvc.perform(get("/api/reporting/investigations/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.byStage[0].key").value("DELIVERED"))
                .andExpect(jsonPath("$.byStage[0].count").value(2))
                .andExpect(jsonPath("$.byResult[0].key").value("RESOLVED"))
                .andExpect(jsonPath("$.failuresByReason[0].key").value("POISON_CASE"))
                .andExpect(jsonPath("$.failuresByReason[0].count").value(1))
                .andExpect(jsonPath("$.endToEnd.medianSeconds").value(540))
                .andExpect(jsonPath("$.endToEnd.maxSeconds").value(610))
                .andExpect(jsonPath("$.endToEnd.available").doesNotExist())
                .andExpect(jsonPath("$.pastCasesStored").value(2));
    }

    @Test
    void statsWithNothingFinishedIsUnavailableAndOmitsEmptyGroups() throws Exception {
        when(investigations.stats()).thenReturn(new InvestigationStats(
                List.of(),
                List.of(),
                List.of(),
                Available.unavailable(UnavailableReason.NO_DATA_YET),
                0));

        mockMvc.perform(get("/api/reporting/investigations/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.byStage").isEmpty())
                .andExpect(jsonPath("$.byResult").isEmpty())
                .andExpect(jsonPath("$.failuresByReason").isEmpty())
                .andExpect(jsonPath("$.endToEnd.available").value(false))
                .andExpect(jsonPath("$.endToEnd.reason").value("NO_DATA_YET"))
                .andExpect(jsonPath("$.pastCasesStored").value(0));
    }

    @Test
    void listUsesFiltersPageAndLeavesAttemptsNullWithoutAResult() throws Exception {
        InvestigationListItem waiting = new InvestigationListItem(
                "int-002", "PHASE_3", "RECEIVED", null, null,
                Instant.parse("2026-11-13T15:50:00Z"), null, null);
        when(investigations.list(eq("RECEIVED"), isNull(), eq("PHASE_3"), eq(new PageParams(0, 25))))
                .thenReturn(new PageResult<>(List.of(waiting), 0, 25, 1));

        mockMvc.perform(get("/api/reporting/investigations")
                        .param("status", "RECEIVED")
                        .param("sourcePhase", "PHASE_3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(25))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].caseId").value("int-002"))
                .andExpect(jsonPath("$.items[0].resultStatus").value(nullValue()))
                .andExpect(jsonPath("$.items[0].attempts").value(nullValue()))
                .andExpect(jsonPath("$.items[0].receivedAt").value("2026-11-13T15:50:00Z"))
                .andExpect(jsonPath("$.items[0].finishedAt").value(nullValue()));
    }

    @Test
    void listAcceptsFailedAsAStatusFilter() throws Exception {
        when(investigations.list(eq("FAILED"), eq("FAILED"), isNull(), eq(new PageParams(0, 25))))
                .thenReturn(new PageResult<>(List.of(), 0, 25, 0));

        mockMvc.perform(get("/api/reporting/investigations")
                        .param("status", "FAILED")
                        .param("result", "FAILED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void listPageTwoKeepsTheRequestedPage() throws Exception {
        when(investigations.list(isNull(), isNull(), isNull(), eq(new PageParams(2, 25))))
                .thenReturn(new PageResult<>(List.of(), 2, 25, 197));

        mockMvc.perform(get("/api/reporting/investigations").param("page", "2").param("size", "25"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(25))
                .andExpect(jsonPath("$.total").value(197));
    }

    @Test
    void unknownFilterAndBadPagingAre400() throws Exception {
        mockMvc.perform(get("/api/reporting/investigations").param("status", "DONE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Unknown status: DONE"));
        mockMvc.perform(get("/api/reporting/investigations").param("result", "MAYBE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Unknown result: MAYBE"));
        mockMvc.perform(get("/api/reporting/investigations").param("sourcePhase", "PHASE_9"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Unknown sourcePhase: PHASE_9"));
        mockMvc.perform(get("/api/reporting/investigations").param("size", "101"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/reporting/investigations").param("page", "-1"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(investigations);
    }

    @Test
    void detailMapsSnakeCaseEvidenceToCamelCase() throws Exception {
        StoredResult result = new StoredResult(
                "RESOLVED",
                "Gateway fee deducted before settlement",
                List.of(new EvidenceView("transaction", "evt_bank_fee_001")),
                List.of(
                        new EvidenceView("transaction", "evt_bank_fee_001"),
                        new EvidenceView("past_case", "case-07")),
                null,
                1,
                "gemini-3.8-flash",
                Instant.parse("2026-11-13T15:59:00Z"));
        when(investigations.find("int-001")).thenReturn(Optional.of(new InvestigationDetail(
                "int-001",
                "PHASE_3",
                List.of("TXN-FEE-001"),
                "DELIVERED",
                result,
                Instant.parse("2026-11-13T15:50:00Z"),
                Instant.parse("2026-11-13T15:59:00Z"),
                Instant.parse("2026-11-13T15:59:01Z"),
                1,
                null)));

        mockMvc.perform(get("/api/reporting/investigations/int-001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.caseId").value("int-001"))
                .andExpect(jsonPath("$.transactionIds[0]").value("TXN-FEE-001"))
                .andExpect(jsonPath("$.result.status").value("RESOLVED"))
                .andExpect(jsonPath("$.result.rootCause").value("Gateway fee deducted before settlement"))
                .andExpect(jsonPath("$.result.citedEvidence[0].kind").value("transaction"))
                .andExpect(jsonPath("$.result.citedEvidence[0].refId").value("evt_bank_fee_001"))
                .andExpect(jsonPath("$.result.examinedEvidence[1].kind").value("past_case"))
                .andExpect(jsonPath("$.result.examinedEvidence[1].refId").value("case-07"))
                .andExpect(jsonPath("$.result.failureReason").value(nullValue()))
                .andExpect(jsonPath("$.result.attempts").value(1))
                .andExpect(jsonPath("$.result.model").value("gemini-3.8-flash"))
                .andExpect(jsonPath("$.result.investigatedAt").value("2026-11-13T15:59:00Z"))
                .andExpect(jsonPath("$.result.schema_version").doesNotExist())
                .andExpect(jsonPath("$.result.ref_id").doesNotExist())
                .andExpect(jsonPath("$.deliveryAttempts").value(1))
                .andExpect(jsonPath("$.lastError").value(nullValue()))
                .andExpect(jsonPath("$.deliveredAt").value("2026-11-13T15:59:01Z"));
    }

    @Test
    void detailWithNoResultHasNullResult() throws Exception {
        when(investigations.find("int-002")).thenReturn(Optional.of(new InvestigationDetail(
                "int-002", "PHASE_6", List.of("TXN-A", "TXN-B"), "RECEIVED", null,
                Instant.parse("2026-11-13T15:50:00Z"), null, null, 0, null)));

        mockMvc.perform(get("/api/reporting/investigations/int-002"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sourcePhase").value("PHASE_6"))
                .andExpect(jsonPath("$.transactionIds[1]").value("TXN-B"))
                .andExpect(jsonPath("$.result").value(nullValue()))
                .andExpect(jsonPath("$.deliveryAttempts").value(0));
    }

    @Test
    void missingCaseIs404() throws Exception {
        when(investigations.find("missing")).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/reporting/investigations/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("No investigation for case id: missing"));
    }
}
