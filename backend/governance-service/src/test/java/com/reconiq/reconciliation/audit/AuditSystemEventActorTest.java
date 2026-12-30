package com.reconiq.reconciliation.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.reconiq.reconciliation.security.TokenRoles;

import jakarta.persistence.EntityManager;

@SpringBootTest
@AutoConfigureMockMvc
@Import(AuditSystemEventActorTest.OAuthTestConfig.class)
class AuditSystemEventActorTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AuditRecordRepository auditRecordRepository;

    @Autowired
    private AuditChainHeadRepository chainHeadRepository;

    @Autowired
    private AuditService auditService;

    @Autowired
    private EntityManager entityManager;

    @BeforeEach
    void clear() {
        auditRecordRepository.deleteAll();
        chainHeadRepository.deleteAll();
    }

    @Test
    void systemEventPersistsActorAndExposesItThroughTheAuditReadApi() throws Exception {
        mockMvc.perform(post("/api/audit/system-events")
                        .with(reviewer("asha"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"actor":"admin","role":"ADMIN","action":"APPROVE","source":"reporting-service","details":"caseId=int-001; reviewer=asha"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.actor").value("asha"))
                .andExpect(jsonPath("$.action").value("APPROVE"))
                .andExpect(jsonPath("$.source").value("reporting-service"))
                .andExpect(jsonPath("$.details").value("caseId=int-001; reviewer=asha"));

        entityManager.clear();
        assertEquals(1, auditRecordRepository.count());
        AuditRecord stored = auditRecordRepository.findAll().get(0);
        assertEquals("SYSTEM", stored.getEventType());
        assertEquals("asha", stored.getActor());
        assertEquals("REVIEWER", stored.getActorRoles());
        assertEquals("APPROVE", stored.getAction());
        assertEquals("reporting-service", stored.getSource());
        assertEquals("caseId=int-001; reviewer=asha", stored.getDetails());
        assertEquals(AuditRecordHasher.createHash(stored), stored.getRecordHash());
        assertTrue(auditService.isRecordIntact(stored));

        mockMvc.perform(get("/api/admin/audit").param("actor", "asha").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRecords").value(1))
                .andExpect(jsonPath("$.items[0].actor").value("asha"))
                .andExpect(jsonPath("$.items[0].action").value("APPROVE"))
                .andExpect(jsonPath("$.items[0].source").value("reporting-service"))
                .andExpect(jsonPath("$.items[0].details").value("caseId=int-001; reviewer=asha"))
                .andExpect(jsonPath("$.items[0].eventType").value("SYSTEM"));
    }

    @Test
    void viewerCannotForgeAnApprovalByAnAdmin() throws Exception {
        mockMvc.perform(post("/api/audit/system-events")
                        .with(jwt().jwt(token -> token.subject("v-1").claim("preferred_username", "viewer"))
                                .authorities(TokenRoles.fromRoleNames(List.of("VIEWER"))))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"actor":"admin","action":"APPROVE","source":"reporting-service","details":"caseId=FORGED"}
                                """))
                .andExpect(status().isForbidden());
        assertEquals(0, auditRecordRepository.count());
    }

    @Test
    void unauthenticatedSystemEventRemainsUnauthorized() throws Exception {
        mockMvc.perform(post("/api/audit/system-events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"actor":"asha","action":"APPROVE","source":"reporting-service","details":"caseId=int-001; reviewer=asha"}
                                """))
                .andExpect(status().isUnauthorized());
        assertEquals(0, auditRecordRepository.count());
    }

    private static RequestPostProcessor reviewer(String username) {
        return jwt().jwt(token -> token.subject("id-of-" + username).claim("preferred_username", username))
                .authorities(TokenRoles.fromRoleNames(List.of("REVIEWER")));
    }

    private static RequestPostProcessor admin() {
        return jwt().jwt(token -> token.subject("admin-1"))
                .authorities(TokenRoles.fromRoleNames(List.of("ADMIN")));
    }

    @TestConfiguration
    static class OAuthTestConfig {

        @Bean
        ClientRegistrationRepository clientRegistrationRepository() {
            ClientRegistration registration = ClientRegistration.withRegistrationId("reconiq")
                    .clientId("test-client")
                    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                    .authorizationUri("http://127.0.0.1:9/oauth/authorize")
                    .tokenUri("http://127.0.0.1:9/oauth/token")
                    .userInfoUri("http://127.0.0.1:9/userinfo")
                    .jwkSetUri("http://127.0.0.1:9/jwks")
                    .issuerUri("http://127.0.0.1:9")
                    .scope("openid")
                    .build();
            return new InMemoryClientRegistrationRepository(registration);
        }

        @Bean
        JwtDecoder jwtDecoder() {
            return token -> {
                throw new UnsupportedOperationException("JWT decoding is not used in these tests");
            };
        }
    }
}
