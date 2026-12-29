package com.reconiq.reporting.security;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.reconiq.reporting.health.HealthService;
import com.reconiq.reporting.investigations.InvestigationRepository;
import com.reconiq.reporting.review.Phase5Client;

/**
 * Part 7.9 finding: 401 and 403 written by the security filters must carry the CORS header, or the browser
 * reports a network error and the dashboard cannot react (send to Sign in on 401, show Access denied on 403).
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "reporting.auth-mode=keycloak",
        "OIDC_ISSUER_URI=http://127.0.0.1:9",
        "reporting.cors.allowed-origins=http://localhost:5173"
})
class CorsOnSecurityErrorsTest {

    private static final String DASHBOARD = "http://localhost:5173";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private Phase5Client phase5;

    @MockitoBean
    private InvestigationRepository investigations;

    @MockitoBean
    private HealthService health;

    @BeforeEach
    void tokens() {
        when(jwtDecoder.decode(anyString())).thenAnswer(invocation -> {
            if (!"viewer-token".equals(invocation.getArgument(0))) {
                throw new BadJwtException("Invalid JWT");
            }
            return Jwt.withTokenValue("token")
                    .header("alg", "RS256")
                    .subject("viewer-id")
                    .claim("preferred_username", "viewer")
                    .claim("roles", List.of("default-roles-reconiq"))
                    .issuedAt(Instant.parse("2026-12-21T10:00:00Z"))
                    .expiresAt(Instant.parse("2026-12-21T11:00:00Z"))
                    .build();
        });
        when(health.runtimeCounters()).thenReturn(Map.of("status", "ok"));
    }

    @Test
    void missingTokenIs401WithCorsHeader() throws Exception {
        mockMvc.perform(get("/api/reporting/me").header("Origin", DASHBOARD))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Access-Control-Allow-Origin", DASHBOARD))
                .andExpect(jsonPath("$.error").value("Authentication required"));
    }

    @Test
    void expiredOrBadTokenIs401WithCorsHeader() throws Exception {
        mockMvc.perform(get("/api/reporting/overview")
                        .header("Origin", DASHBOARD)
                        .header("Authorization", "Bearer expired-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Access-Control-Allow-Origin", DASHBOARD));
    }

    @Test
    void viewerApprovingIs403WithCorsHeader() throws Exception {
        mockMvc.perform(post("/api/reporting/review/seed-fee-001/approve")
                        .header("Origin", DASHBOARD)
                        .header("Authorization", "Bearer viewer-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"FEE_WRITE_OFF\"}"))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Access-Control-Allow-Origin", DASHBOARD))
                .andExpect(jsonPath("$.error").value("Role not allowed"));
    }

    @Test
    void viewerReadingRuntimeCountersIs403WithCorsHeader() throws Exception {
        mockMvc.perform(get("/api/reporting/runtime-counters")
                        .header("Origin", DASHBOARD)
                        .header("Authorization", "Bearer viewer-token"))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Access-Control-Allow-Origin", DASHBOARD));
    }

    @Test
    void otherOriginsStillGetNoCorsHeader() throws Exception {
        mockMvc.perform(get("/api/reporting/me").header("Origin", "http://evil.example"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }
}
