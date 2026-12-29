package com.reconiq.reporting.review;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reconiq.reporting.common.ApiExceptionHandler;
import com.reconiq.reporting.common.ConflictException;
import com.reconiq.reporting.common.UnprocessableException;
import com.reconiq.reporting.config.DevHeaderCurrentUser;
import com.reconiq.reporting.security.ReportingSecurityConfiguration;
import com.reconiq.reporting.investigations.EvidenceView;
import com.reconiq.reporting.investigations.InvestigationDetail;
import com.reconiq.reporting.investigations.InvestigationRepository;
import com.reconiq.reporting.investigations.StoredResult;

@WebMvcTest(ReviewController.class)
@Import({ApiExceptionHandler.class, DevHeaderCurrentUser.class, ReviewService.class, ReportingSecurityConfiguration.class})
class ReviewControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper mapper;

    @MockitoBean
    private Phase5Client phase5;

    @MockitoBean
    private InvestigationRepository investigations;

    @MockitoBean
    private AuditClient audit;

    @Test
    void queueProxyReturnsEnrichedPendingCases() throws Exception {
        when(phase5.listPendingReview()).thenReturn(mapper.readTree("""
                [
                  {
                    "caseId": "int-001",
                    "state": "PENDING_REVIEW",
                    "discrepancyAmount": 12.50,
                    "currency": "INR",
                    "reason": "Currency mismatch",
                    "waitingSeconds": 3600,
                    "transactionIds": ["TXN-FEE-001"]
                  }
                ]
                """));
        when(investigations.find("int-001")).thenReturn(Optional.of(detail(
                "int-001",
                "Gateway fee deducted before settlement",
                List.of(new EvidenceView("transaction", "evt_bank_fee_001")))));

        mockMvc.perform(get("/api/reporting/review/queue").header("X-Dev-User", "asha|REVIEWER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].caseId").value("int-001"))
                .andExpect(jsonPath("$.items[0].state").value("PENDING_REVIEW"))
                .andExpect(jsonPath("$.items[0].reason").value("Currency mismatch"))
                .andExpect(jsonPath("$.items[0].waitingSeconds").value(3600))
                .andExpect(jsonPath("$.items[0].transactionIds[0]").value("TXN-FEE-001"))
                .andExpect(jsonPath("$.items[0].discrepancy.value").value("12.50"))
                .andExpect(jsonPath("$.items[0].discrepancy.currency").value("INR"))
                .andExpect(jsonPath("$.items[0].rootCause").value("Gateway fee deducted before settlement"))
                .andExpect(jsonPath("$.items[0].citedEvidence[0].kind").value("transaction"))
                .andExpect(jsonPath("$.items[0].citedEvidence[0].refId").value("evt_bank_fee_001"))
                .andExpect(jsonPath("$.total").value(1));
    }

    @Test
    void missingPhase5ListReturnsUnavailable() throws Exception {
        when(phase5.listPendingReview()).thenThrow(new Phase5ListMissingException());

        mockMvc.perform(get("/api/reporting/review/queue").header("X-Dev-User", "asha|REVIEWER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.reason").value("PHASE5_LIST_MISSING"));
        verifyNoInteractions(investigations);
    }

    @Test
    void queueEnrichmentMatchesByCaseId() throws Exception {
        when(phase5.listPendingReview()).thenReturn(mapper.readTree("""
                [
                  {"caseId": "case-a", "state": "PENDING_REVIEW"},
                  {"caseId": "case-b", "state": "PENDING_REVIEW"}
                ]
                """));
        when(investigations.find("case-a")).thenReturn(Optional.of(detail(
                "case-a", "Cause A", List.of(new EvidenceView("transaction", "evt-a")))));
        when(investigations.find("case-b")).thenReturn(Optional.of(detail(
                "case-b", "Cause B", List.of(new EvidenceView("past_case", "case-07")))));

        mockMvc.perform(get("/api/reporting/review/queue").header("X-Dev-User", "ravi|ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].caseId").value("case-a"))
                .andExpect(jsonPath("$.items[0].rootCause").value("Cause A"))
                .andExpect(jsonPath("$.items[0].citedEvidence[0].refId").value("evt-a"))
                .andExpect(jsonPath("$.items[1].caseId").value("case-b"))
                .andExpect(jsonPath("$.items[1].rootCause").value("Cause B"))
                .andExpect(jsonPath("$.items[1].citedEvidence[0].refId").value("case-07"));
    }

    @Test
    void phase5CaseListKeepsOnlyPendingReviewCases() throws Exception {
        when(phase5.listPendingReview()).thenReturn(mapper.readTree("""
                [
                  {"caseId": "done-1", "state": "CLOSED", "discrepancyAmount": 5.00, "anomalyScore": 0.1},
                  {"caseId": "wait-1", "state": "PENDING_REVIEW", "discrepancyAmount": 42.50, "anomalyScore": 0.9},
                  {"caseId": "auto-1", "state": "AUTO_RESOLVED", "discrepancyAmount": 1.00, "anomalyScore": 0.2}
                ]
                """));

        mockMvc.perform(get("/api/reporting/review/queue").header("X-Dev-User", "asha|REVIEWER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].caseId").value("wait-1"))
                .andExpect(jsonPath("$.items[0].discrepancyAmount").value(42.5));
    }

    @Test
    void waitingTimeComesFromTheLatestMoveIntoPendingReview() throws Exception {
        Instant pendingAt = Instant.now().minusSeconds(600);
        when(phase5.listPendingReview()).thenReturn(mapper.readTree("""
                [{"caseId": "wait-1", "state": "PENDING_REVIEW"}]
                """));
        when(phase5.history("wait-1")).thenReturn(mapper.readTree("""
                {
                  "snapshot": {"caseId": "wait-1", "state": "PENDING_REVIEW"},
                  "auditEntries": [
                    {"toState": "INVESTIGATING", "transitionedAt": "%s"},
                    {"toState": "PENDING_REVIEW", "transitionedAt": "%s"}
                  ]
                }
                """.formatted(pendingAt.minusSeconds(60), pendingAt)));

        mockMvc.perform(get("/api/reporting/review/queue").header("X-Dev-User", "asha|REVIEWER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].pendingSince").value(pendingAt.toString()))
                .andExpect(jsonPath("$.items[0].waitingSeconds").value(org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.greaterThanOrEqualTo(600), org.hamcrest.Matchers.lessThan(700))));
    }

    @Test
    void failedHistoryLookupLeavesWaitingTimeUnknown() throws Exception {
        when(phase5.listPendingReview()).thenReturn(mapper.readTree("""
                [{"caseId": "wait-1", "state": "PENDING_REVIEW"}]
                """));
        when(phase5.history("wait-1")).thenThrow(new RuntimeException("Phase 5 down"));

        mockMvc.perform(get("/api/reporting/review/queue").header("X-Dev-User", "asha|REVIEWER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].caseId").value("wait-1"))
                .andExpect(jsonPath("$.items[0].waitingSeconds").doesNotExist());
    }

    @Test
    void missingInvestigationDoesNotFabricateEvidence() throws Exception {
        when(phase5.listPendingReview()).thenReturn(mapper.readTree("""
                [{"caseId": "orphan-1", "state": "PENDING_REVIEW", "reason": "Needs review"}]
                """));
        when(investigations.find("orphan-1")).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/reporting/review/queue").header("X-Dev-User", "asha|REVIEWER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].caseId").value("orphan-1"))
                .andExpect(jsonPath("$.items[0].reason").value("Needs review"))
                .andExpect(jsonPath("$.items[0].rootCause").value(nullValue()))
                .andExpect(jsonPath("$.items[0].citedEvidence").value(nullValue()));
    }

    @Test
    void historyProxyPassesThroughPhase5Body() throws Exception {
        when(phase5.history("int-001")).thenReturn(mapper.readTree("""
                {
                  "snapshot": {"caseId": "int-001", "state": "PENDING_REVIEW"},
                  "auditEntries": [
                    {"caseId": "int-001", "fromState": "INVESTIGATING", "toState": "PENDING_REVIEW", "actor": "system"}
                  ]
                }
                """));

        mockMvc.perform(get("/api/reporting/review/int-001/history").header("X-Dev-User", "ravi|ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshot.caseId").value("int-001"))
                .andExpect(jsonPath("$.snapshot.state").value("PENDING_REVIEW"))
                .andExpect(jsonPath("$.auditEntries[0].toState").value("PENDING_REVIEW"))
                .andExpect(jsonPath("$.auditEntries[0].actor").value("system"))
                .andExpect(jsonPath("$.auditEntries.length()").value(1));
    }

    @Test
    void reviewerIdentityComesFromCurrentUserNotTheBody() throws Exception {
        when(phase5.approve(eq("int-001"), anyMap())).thenReturn(snapshot("CLOSED"));

        mockMvc.perform(post("/api/reporting/review/int-001/approve")
                        .header("X-Dev-User", "asha|REVIEWER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"action":"FEE_WRITE_OFF","notes":"Bank fee confirmed","reviewerId":"attacker","actor":"attacker"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("CLOSED"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(phase5).approve(eq("int-001"), payload.capture());
        org.assertj.core.api.Assertions.assertThat(payload.getValue().get("reviewerId")).isEqualTo("asha");
        org.assertj.core.api.Assertions.assertThat(payload.getValue().get("reviewerId")).isNotEqualTo("attacker");
    }

    @Test
    void reviewerCanApproveRejectAndReopen() throws Exception {
        when(phase5.approve(eq("int-001"), anyMap())).thenReturn(snapshot("CLOSED"));
        when(phase5.reject(eq("int-002"), anyMap())).thenReturn(snapshot("REJECTED"));
        when(phase5.reopen(eq("int-003"), anyMap())).thenReturn(snapshot("INVESTIGATING"));

        mockMvc.perform(post("/api/reporting/review/int-001/approve")
                        .header("X-Dev-User", "asha|REVIEWER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"FEE_WRITE_OFF\",\"notes\":\"ok\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("CLOSED"));
        mockMvc.perform(post("/api/reporting/review/int-002/reject")
                        .header("X-Dev-User", "asha|REVIEWER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notes\":\"Evidence doesn't support the root cause\",\"closeImmediately\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("REJECTED"));
        mockMvc.perform(post("/api/reporting/review/int-003/reopen")
                        .header("X-Dev-User", "asha|REVIEWER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Needs a second look\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("INVESTIGATING"));

        verify(audit).recordSuccessfulReview("APPROVE", "int-001", "asha");
        verify(audit).recordSuccessfulReview("REJECT", "int-002", "asha");
        verify(audit).recordSuccessfulReview("REOPEN", "int-003", "asha");
    }

    @Test
    void adminCanViewQueueAndHistoryButCannotAct() throws Exception {
        when(phase5.listPendingReview()).thenReturn(mapper.readTree("[]"));
        when(phase5.history("int-001")).thenReturn(mapper.readTree("{\"snapshot\":{\"caseId\":\"int-001\"},\"auditEntries\":[]}"));

        mockMvc.perform(get("/api/reporting/review/queue").header("X-Dev-User", "ravi|ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());
        mockMvc.perform(get("/api/reporting/review/int-001/history").header("X-Dev-User", "ravi|ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshot.caseId").value("int-001"));

        mockMvc.perform(post("/api/reporting/review/int-001/approve")
                        .header("X-Dev-User", "ravi|ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"FEE_WRITE_OFF\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Role not allowed"));
        mockMvc.perform(post("/api/reporting/review/int-001/reject")
                        .header("X-Dev-User", "ravi|ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notes\":\"no\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/reporting/review/int-001/reopen")
                        .header("X-Dev-User", "ravi|ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"no\"}"))
                .andExpect(status().isForbidden());

        verify(phase5, never()).approve(any(), anyMap());
        verify(phase5, never()).reject(any(), anyMap());
        verify(phase5, never()).reopen(any(), anyMap());
        verifyNoInteractions(audit);
    }

    @Test
    void phase5ConflictBecomesAlreadyDecidedMessage() throws Exception {
        when(phase5.approve(eq("int-001"), anyMap()))
                .thenThrow(new ConflictException("Already decided by someone else"));

        mockMvc.perform(post("/api/reporting/review/int-001/approve")
                        .header("X-Dev-User", "asha|REVIEWER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"FEE_WRITE_OFF\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Already decided by someone else"));
        verify(audit, never()).recordSuccessfulReview(any(), any(), any());
    }

    @Test
    void phase5ValidationMessageIsPreserved() throws Exception {
        when(phase5.reject(eq("int-001"), anyMap()))
                .thenThrow(new UnprocessableException("notes: must not be blank"));

        mockMvc.perform(post("/api/reporting/review/int-001/reject")
                        .header("X-Dev-User", "asha|REVIEWER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notes\":\"\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error").value("notes: must not be blank"));
        verify(audit, never()).recordSuccessfulReview(any(), any(), any());
    }

    @Test
    void successfulActionAsksAuditOnce() throws Exception {
        when(phase5.approve(eq("int-001"), anyMap())).thenReturn(snapshot("CLOSED"));

        mockMvc.perform(post("/api/reporting/review/int-001/approve")
                        .header("X-Dev-User", "asha|REVIEWER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"LEDGER_ADJUSTMENT\"}"))
                .andExpect(status().isOk());

        verify(audit, times(1)).recordSuccessfulReview("APPROVE", "int-001", "asha");
    }

    @Test
    void failedActionDoesNotTriggerAudit() throws Exception {
        when(phase5.reopen(eq("int-001"), anyMap()))
                .thenThrow(new ConflictException("Already decided by someone else"));

        mockMvc.perform(post("/api/reporting/review/int-001/reopen")
                        .header("X-Dev-User", "asha|REVIEWER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Needs a second look\"}"))
                .andExpect(status().isConflict());

        verify(audit, never()).recordSuccessfulReview(any(), any(), any());
    }

    private JsonNode snapshot(String state) throws Exception {
        return mapper.readTree("{\"caseId\":\"int-001\",\"state\":\"" + state + "\"}");
    }

    private static InvestigationDetail detail(String caseId, String rootCause, List<EvidenceView> cited) {
        StoredResult result = new StoredResult(
                "RESOLVED",
                rootCause,
                cited,
                cited,
                null,
                1,
                "gemini-3.8-flash",
                Instant.parse("2026-11-13T15:59:00Z"));
        return new InvestigationDetail(
                caseId,
                "PHASE_3",
                List.of("TXN-FEE-001"),
                "DELIVERED",
                result,
                Instant.parse("2026-11-13T15:50:00Z"),
                Instant.parse("2026-11-13T15:59:00Z"),
                Instant.parse("2026-11-13T15:59:01Z"),
                1,
                null);
    }
}
