package com.reconiq.reporting.common;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import com.reconiq.reporting.security.ReportingSecurityConfiguration;

@WebMvcTest(PingController.class)
@Import(ReportingSecurityConfiguration.class)
class PingControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void pingAnswersOk() throws Exception {
        mockMvc.perform(get("/api/reporting/ping"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));
    }
}
