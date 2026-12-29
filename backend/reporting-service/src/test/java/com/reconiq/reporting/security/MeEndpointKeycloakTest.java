package com.reconiq.reporting.security;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.reconiq.reporting.health.HealthService;
import com.reconiq.reporting.investigations.InvestigationRepository;
import com.reconiq.reporting.review.Phase5Client;

/** Keycloak mode: /me comes from the verified token, and needs one. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "reporting.auth-mode=keycloak",
        "OIDC_ISSUER_URI=http://127.0.0.1:9"
})
class MeEndpointKeycloakTest {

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
        when(jwtDecoder.decode(anyString())).thenAnswer(invocation -> switch ((String) invocation.getArgument(0)) {
            // Keycloak puts its default realm roles in the claim too; they must not change the role.
            case "viewer-token" -> jwt("viewer", List.of("default-roles-reconiq", "offline_access"));
            case "reviewer-token" -> jwt("reviewer", List.of("default-roles-reconiq", "REVIEWER"));
            case "admin-token" -> jwt("admin", List.of("ADMIN", "REVIEWER"));
            default -> throw new BadJwtException("Invalid JWT");
        });
        when(health.runtimeCounters()).thenReturn(Map.of("status", "ok"));
    }

    @Test
    void viewerWithOnlyDefaultRolesIsAViewer() throws Exception {
        mockMvc.perform(get("/api/reporting/me").header("Authorization", "Bearer viewer-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("viewer"))
                .andExpect(jsonPath("$.role").value("VIEWER"))
                .andExpect(jsonPath("$.authMode").value("keycloak"));
    }

    @Test
    void reviewerTokenIsAReviewer() throws Exception {
        mockMvc.perform(get("/api/reporting/me").header("Authorization", "Bearer reviewer-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("REVIEWER"));
    }

    @Test
    void adminWinsOverReviewer() throws Exception {
        mockMvc.perform(get("/api/reporting/me").header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"));
    }

    @Test
    void noTokenIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/reporting/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Authentication required"));
    }

    @Test
    void devHeaderIsIgnoredInKeycloakMode() throws Exception {
        mockMvc.perform(get("/api/reporting/me").header("X-Dev-User", "mallory|ADMIN"))
                .andExpect(status().isUnauthorized());
    }

    private static Jwt jwt(String username, List<String> roles) {
        return Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .subject(username + "-id")
                .claim("preferred_username", username)
                .claim("roles", roles)
                .issuedAt(Instant.parse("2026-12-21T10:00:00Z"))
                .expiresAt(Instant.parse("2026-12-21T11:00:00Z"))
                .build();
    }
}
