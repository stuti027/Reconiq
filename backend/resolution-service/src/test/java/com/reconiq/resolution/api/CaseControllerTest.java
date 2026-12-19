package com.reconiq.resolution.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.reconiq.resolution.api.dto.CreateCaseRequest;
import com.reconiq.resolution.api.dto.UpdateCaseRequest;
import com.reconiq.resolution.port.CaseSnapshot;
import com.reconiq.resolution.port.CaseState;
import com.reconiq.resolution.service.CaseService;
import com.reconiq.resolution.workflow.CaseNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(CaseController.class)
class CaseControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private CaseService caseService;

    @Test
    void createCaseShouldReturn201() throws Exception {
        CreateCaseRequest request = new CreateCaseRequest(
                "CASE-001",
                List.of("EVENT-001", "EVENT-002"),
                new BigDecimal("150.00"),
                new BigDecimal("0.85"),
                null
        );

        CaseSnapshot snapshot = new CaseSnapshot(
                "CASE-001",
                CaseState.OPEN,
                request.transactionIds(),
                request.discrepancyAmount(),
                request.anomalyScore()
        );

        when(caseService.createCase(any(CreateCaseRequest.class)))
                .thenReturn(snapshot);

        mockMvc.perform(post("/api/v1/cases")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.caseId").value("CASE-001"))
                .andExpect(jsonPath("$.state").value("OPEN"));
    }

    @Test
    void createCaseShouldRejectInvalidRequest() throws Exception {
        String invalidRequest = """
                {
                    "caseId": "",
                    "transactionIds": [],
                    "discrepancyAmount": -10,
                    "anomalyScore": 1.5
                }
                """;

        mockMvc.perform(post("/api/v1/cases")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidRequest))
                .andExpect(status().isUnprocessableEntity());

        verify(caseService, never())
                .createCase(any(CreateCaseRequest.class));
    }

    @Test
    void getAllCasesShouldReturnCaseList() throws Exception {
        CaseSnapshot snapshot = sampleCase("CASE-001");

        when(caseService.getAllCases()).thenReturn(List.of(snapshot));

        mockMvc.perform(get("/api/v1/cases"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].caseId").value("CASE-001"))
                .andExpect(jsonPath("$[0].state").value("OPEN"));
    }

    @Test
    void getCaseShouldReturnExistingCase() throws Exception {
        when(caseService.getCase("CASE-001"))
                .thenReturn(sampleCase("CASE-001"));

        mockMvc.perform(get("/api/v1/cases/CASE-001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.caseId").value("CASE-001"))
                .andExpect(jsonPath("$.discrepancyAmount").value(150.00));
    }

    @Test
    void getCaseShouldReturn404WhenMissing() throws Exception {
        when(caseService.getCase("UNKNOWN"))
                .thenThrow(new CaseNotFoundException("UNKNOWN"));

        mockMvc.perform(get("/api/v1/cases/UNKNOWN"))
                .andExpect(status().isNotFound());
    }

    @Test
    void updateCaseShouldReturnUpdatedCase() throws Exception {
        UpdateCaseRequest request = new UpdateCaseRequest(
                List.of("EVENT-003"),
                new BigDecimal("250.00"),
                new BigDecimal("0.90")
        );

        CaseSnapshot updated = new CaseSnapshot(
                "CASE-001",
                CaseState.INVESTIGATING,
                request.transactionIds(),
                request.discrepancyAmount(),
                request.anomalyScore()
        );

        when(caseService.updateCase(
                eq("CASE-001"),
                any(UpdateCaseRequest.class)
        )).thenReturn(updated);

        mockMvc.perform(put("/api/v1/cases/CASE-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("INVESTIGATING"))
                .andExpect(jsonPath("$.discrepancyAmount").value(250.00));
    }

    @Test
    void deleteCaseShouldReturn204() throws Exception {
        doNothing().when(caseService).deleteCase("CASE-001");

        mockMvc.perform(delete("/api/v1/cases/CASE-001"))
                .andExpect(status().isNoContent());

        verify(caseService).deleteCase("CASE-001");
    }

    private CaseSnapshot sampleCase(String caseId) {
        return new CaseSnapshot(
                caseId,
                CaseState.OPEN,
                List.of("EVENT-001", "EVENT-002"),
                new BigDecimal("150.00"),
                new BigDecimal("0.85")
        );
    }
}
