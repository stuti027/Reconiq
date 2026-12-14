package com.reconiq.reporting.security;

import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.reconiq.reporting.investigations.InvestigationRepository;
import com.reconiq.reporting.review.Phase5Client;

@SpringBootTest
@AutoConfigureMockMvc
@Import(KeycloakSecurityTest.RuntimeCountersProbe.class)
@TestPropertySource(properties = {
        "reporting.auth-mode=keycloak",
        "OIDC_ISSUER_URI=http://127.0.0.1:9"
})
class KeycloakSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper mapper;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private Phase5Client phase5;

    @MockitoBean
    private InvestigationRepository investigations;

    @BeforeEach
    void tokens() {
        when(jwtDecoder.decode(anyString())).thenAnswer(invocation -> decode(invocation.getArgument(0)));
    }

    @Test
    void validJwtAuthenticatesTheCaller() throws Exception {
        mockMvc.perform(get("/api/reporting/ping").header("Authorization", "Bearer viewer-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));
    }

    @Test
    void invalidJwtIsRejected() throws Exception {
        mockMvc.perform(get("/api/reporting/ping").header("Authorization", "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void missingJwtIsRejected() throws Exception {
        mockMvc.perform(get("/api/reporting/ping"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void realmRolesAreMappedForAuthorization() throws Exception {
        when(phase5.approve(eq("int-001"), anyMap())).thenReturn(mapper.readTree("{\"state\":\"CLOSED\"}"));

        mockMvc.perform(post("/api/reporting/review/int-001/approve")
                        .header("Authorization", "Bearer reviewer-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"FEE_WRITE_OFF\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/reporting/runtime-counters").header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/reporting/review/int-001/approve")
                        .header("Authorization", "Bearer viewer-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"FEE_WRITE_OFF\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void viewerCannotApprove() throws Exception {
        mockMvc.perform(post("/api/reporting/review/int-001/approve")
                        .header("Authorization", "Bearer viewer-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"FEE_WRITE_OFF\"}"))
                .andExpect(status().isForbidden());
        verify(phase5, never()).approve(eq("int-001"), anyMap());
    }

    @Test
    void reviewerCanApprove() throws Exception {
        when(phase5.approve(eq("int-001"), anyMap())).thenReturn(mapper.readTree("{\"state\":\"CLOSED\"}"));

        mockMvc.perform(post("/api/reporting/review/int-001/approve")
                        .header("Authorization", "Bearer reviewer-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"FEE_WRITE_OFF\",\"reviewerId\":\"attacker\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("CLOSED"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(phase5).approve(eq("int-001"), payload.capture());
        org.assertj.core.api.Assertions.assertThat(payload.getValue().get("reviewerId")).isEqualTo("asha");
    }

    @Test
    void adminCannotApprove() throws Exception {
        mockMvc.perform(post("/api/reporting/review/int-001/approve")
                        .header("Authorization", "Bearer admin-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"FEE_WRITE_OFF\"}"))
                .andExpect(status().isForbidden());
        verify(phase5, never()).approve(eq("int-001"), anyMap());
    }

    @Test
    void viewerCannotReadRuntimeCounters() throws Exception {
        mockMvc.perform(get("/api/reporting/runtime-counters").header("Authorization", "Bearer viewer-token"))
                .andExpect(status().isForbidden());
    }

    @Test
    void reviewerCannotReadRuntimeCounters() throws Exception {
        mockMvc.perform(get("/api/reporting/runtime-counters").header("Authorization", "Bearer reviewer-token"))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminCanReadRuntimeCounters() throws Exception {
        mockMvc.perform(get("/api/reporting/runtime-counters").header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));
    }

    @Test
    void anyAuthenticatedRoleCanReadOtherReportingEndpoints() throws Exception {
        mockMvc.perform(get("/api/reporting/ping").header("Authorization", "Bearer viewer-token"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/reporting/ping").header("Authorization", "Bearer reviewer-token"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/reporting/ping").header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk());
    }

    @Test
    void unauthenticatedRequestsCannotAccessProtectedReportingEndpoints() throws Exception {
        mockMvc.perform(get("/api/reporting/ping")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/reporting/investigations")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/reporting/review/queue")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/reporting/review/int-001/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"FEE_WRITE_OFF\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/reporting/runtime-counters")).andExpect(status().isUnauthorized());
    }

    @Test
    void requestHeadersCannotSpoofProductionIdentityOrRoles() throws Exception {
        mockMvc.perform(post("/api/reporting/review/int-001/approve")
                        .header("Authorization", "Bearer viewer-token")
                        .header("X-Dev-User", "asha|REVIEWER")
                        .header("X-Roles", "REVIEWER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"FEE_WRITE_OFF\",\"role\":\"REVIEWER\",\"reviewerId\":\"asha\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/reporting/runtime-counters")
                        .header("Authorization", "Bearer viewer-token")
                        .header("X-Dev-User", "ravi|ADMIN")
                        .header("X-Roles", "ADMIN"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/reporting/runtime-counters")
                        .header("X-Dev-User", "ravi|ADMIN")
                        .header("X-Roles", "ADMIN"))
                .andExpect(status().isUnauthorized());
        verify(phase5, never()).approve(eq("int-001"), anyMap());
    }

    @Test
    void malformedRolesDoNotGrantReviewAccess() throws Exception {
        mockMvc.perform(post("/api/reporting/review/int-001/approve")
                        .header("Authorization", "Bearer malformed-roles-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"FEE_WRITE_OFF\"}"))
                .andExpect(status().isForbidden());
    }

    private static Jwt decode(String token) {
        return switch (token) {
            case "viewer-token" -> jwt("viewer-1", "diya", List.of("VIEWER"));
            case "reviewer-token" -> jwt("reviewer-1", "asha", List.of("REVIEWER"));
            case "admin-token" -> jwt("admin-1", "ravi", List.of("ADMIN"));
            case "malformed-roles-token" -> jwt("user-1", "asha", Map.of("role", "REVIEWER"));
            default -> throw new BadJwtException("Invalid JWT");
        };
    }

    private static Jwt jwt(String subject, String username, Object roles) {
        return Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .subject(subject)
                .claim("preferred_username", username)
                .claim("roles", roles)
                .issuedAt(Instant.parse("2026-09-06T10:00:00Z"))
                .expiresAt(Instant.parse("2026-09-06T11:00:00Z"))
                .build();
    }

    /**
     * The runtime-counters route is defined by the Phase 7 contract and is not implemented yet.
     * This probe lets authorization be checked on that exact path.
     */
    @TestConfiguration
    static class RuntimeCountersProbe {

        @Bean
        RuntimeCountersProbeController runtimeCountersProbeController() {
            return new RuntimeCountersProbeController();
        }
    }

    @RestController
    static class RuntimeCountersProbeController {

        @GetMapping("/api/reporting/runtime-counters")
        Map<String, String> counters() {
            return Map.of("status", "ok");
        }
    }
}
