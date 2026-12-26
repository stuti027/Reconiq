package com.reconiq.reporting.common;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import com.reconiq.reporting.config.DevHeaderCurrentUser;
import com.reconiq.reporting.security.ReportingSecurityConfiguration;

/** Dev mode: /me reflects the X-Dev-User header the role switcher sends. */
@WebMvcTest(MeController.class)
@Import({ApiExceptionHandler.class, DevHeaderCurrentUser.class, ReportingSecurityConfiguration.class})
class MeControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void devHeaderIsTheSignedInUser() throws Exception {
        mockMvc.perform(get("/api/reporting/me").header("X-Dev-User", "asha|REVIEWER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("asha"))
                .andExpect(jsonPath("$.role").value("REVIEWER"))
                .andExpect(jsonPath("$.authMode").value("dev"));
    }

    @Test
    void noHeaderIsTheDefaultViewer() throws Exception {
        mockMvc.perform(get("/api/reporting/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("dev"))
                .andExpect(jsonPath("$.role").value("VIEWER"));
    }

    @Test
    void malformedHeaderIsABadRequest() throws Exception {
        mockMvc.perform(get("/api/reporting/me").header("X-Dev-User", "asha|OWNER"))
                .andExpect(status().isBadRequest());
    }
}
