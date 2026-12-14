package com.reconiq.reporting.security;

import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.reconiq.reporting.investigations.InvestigationRepository;
import com.reconiq.reporting.review.Phase5Client;

@SpringBootTest
@AutoConfigureMockMvc
class DevModeSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper mapper;

    @MockitoBean
    private Phase5Client phase5;

    @MockitoBean
    private InvestigationRepository investigations;

    @Test
    void devModeStillAllowsPingWithoutAToken() throws Exception {
        mockMvc.perform(get("/api/reporting/ping"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));
    }

    @Test
    void devModeStillReadsTheDevUserHeader() throws Exception {
        when(phase5.approve(eq("int-001"), anyMap())).thenReturn(mapper.readTree("{\"state\":\"CLOSED\"}"));

        mockMvc.perform(post("/api/reporting/review/int-001/approve")
                        .header("X-Dev-User", "asha|REVIEWER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"FEE_WRITE_OFF\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("CLOSED"));
    }

    @Test
    void devModeStillRejectsAdminReviewActions() throws Exception {
        mockMvc.perform(post("/api/reporting/review/int-001/approve")
                        .header("X-Dev-User", "ravi|ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"FEE_WRITE_OFF\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Role not allowed"));
    }
}
