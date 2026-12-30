package com.reconiq.reconciliation.audit;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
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

@SpringBootTest
@AutoConfigureMockMvc
@Import(AuditReadApiTest.OAuthTestConfig.class)
class AuditReadApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AuditRecordRepository auditRecordRepository;

    @Autowired
    private AuditChainHeadRepository chainHeadRepository;

    @BeforeEach
    void seed() {
        auditRecordRepository.deleteAll();
        chainHeadRepository.deleteAll();
        save(Instant.parse("2026-09-01T08:00:00Z"), "USER", "asha", "LOGIN", null, null, "hash-old", "sig-old");
        save(Instant.parse("2026-09-02T09:00:00Z"), "SYSTEM", null, "MATCH_FAILED", "PHASE_3", "transaction TXN00006", "hash-sys", "sig-sys");
        save(Instant.parse("2026-09-03T10:00:00Z"), "USER", "ravi", "APPROVE", null, "case-1", "hash-approve", "sig-approve");
        save(Instant.parse("2026-09-04T11:00:00Z"), "USER", "asha", "REJECT", null, "case-2", "hash-reject", "sig-reject");
        save(Instant.parse("2026-09-05T12:00:00Z"), "SYSTEM", null, "AUTO_RESOLVE", "reporting-service", "caseId=int-001", "hash-new", "sig-new");
    }

    @Test
    void adminCanAccessTheEndpoint() throws Exception {
        mockMvc.perform(get("/api/admin/audit").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(5)))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(25))
                .andExpect(jsonPath("$.total").value(5))
                .andExpect(jsonPath("$.totalRecords").value(5))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    @Test
    void reviewerReceivesForbidden() throws Exception {
        mockMvc.perform(get("/api/admin/audit")
                        .with(jwt().authorities(TokenRoles.fromRoleNames(List.of("REVIEWER")))))
                .andExpect(status().isForbidden());
    }

    @Test
    void unauthenticatedRequestIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/admin/audit").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void filtersByFromAndTo() throws Exception {
        mockMvc.perform(get("/api/admin/audit")
                        .param("from", "2026-09-02T09:00:00Z")
                        .param("to", "2026-09-04T11:00:00Z")
                        .with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[*].action", contains("APPROVE", "MATCH_FAILED")))
                .andExpect(jsonPath("$.totalRecords").value(2));
    }

    @Test
    void filtersByEventType() throws Exception {
        mockMvc.perform(get("/api/admin/audit").param("eventType", "SYSTEM").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[*].eventType", contains("SYSTEM", "SYSTEM")))
                .andExpect(jsonPath("$.items[*].action", contains("AUTO_RESOLVE", "MATCH_FAILED")));
    }

    @Test
    void filtersByActor() throws Exception {
        mockMvc.perform(get("/api/admin/audit").param("actor", "asha").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[*].actor", contains("asha", "asha")))
                .andExpect(jsonPath("$.items[*].action", contains("REJECT", "LOGIN")));
    }

    @Test
    void filtersBySource() throws Exception {
        mockMvc.perform(get("/api/admin/audit").param("source", "PHASE_3").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].source").value("PHASE_3"))
                .andExpect(jsonPath("$.items[0].action").value("MATCH_FAILED"));
    }

    @Test
    void paginationReturnsTheRequestedPageAndMetadata() throws Exception {
        mockMvc.perform(get("/api/admin/audit").param("page", "1").param("size", "2").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.total").value(5))
                .andExpect(jsonPath("$.totalRecords").value(5))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[*].action", contains("APPROVE", "MATCH_FAILED")));
    }

    @Test
    void resultsAreNewestFirst() throws Exception {
        mockMvc.perform(get("/api/admin/audit").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].action", contains(
                        "AUTO_RESOLVE", "REJECT", "APPROVE", "MATCH_FAILED", "LOGIN")))
                .andExpect(jsonPath("$.items[0].occurredAt").value("2026-09-05T12:00:00Z"))
                .andExpect(jsonPath("$.items[4].occurredAt").value("2026-09-01T08:00:00Z"));
    }

    @Test
    void combinedFiltersWorkTogether() throws Exception {
        mockMvc.perform(get("/api/admin/audit")
                        .param("from", "2026-09-03T00:00:00Z")
                        .param("to", "2026-09-05T00:00:00Z")
                        .param("eventType", "USER")
                        .param("actor", "asha")
                        .with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].action").value("REJECT"))
                .andExpect(jsonPath("$.items[0].actor").value("asha"))
                .andExpect(jsonPath("$.totalRecords").value(1));
    }

    @Test
    void invalidDateRangeAndPaginationAreRejected() throws Exception {
        mockMvc.perform(get("/api/admin/audit")
                        .param("from", "2026-09-05T00:00:00Z")
                        .param("to", "2026-09-01T00:00:00Z")
                        .with(admin()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("from must be before or equal to to"));

        mockMvc.perform(get("/api/admin/audit").param("from", "not-a-date").with(admin()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid date/time: not-a-date"));

        mockMvc.perform(get("/api/admin/audit").param("page", "-1").with(admin()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("page must be 0 or more"));

        mockMvc.perform(get("/api/admin/audit").param("size", "0").with(admin()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("size must be between 1 and 100"));

        mockMvc.perform(get("/api/admin/audit").param("size", "101").with(admin()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("size must be between 1 and 100"));

        mockMvc.perform(get("/api/admin/audit").param("page", "abc").with(admin()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid value for parameter: page"));
    }

    @Test
    void emptyResultsReturnAValidEmptyPage() throws Exception {
        mockMvc.perform(get("/api/admin/audit").param("actor", "nobody").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(25))
                .andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.totalRecords").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
    }

    @Test
    void responseDoesNotExposeHashOrSignatureMaterial() throws Exception {
        mockMvc.perform(get("/api/admin/audit").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").exists())
                .andExpect(jsonPath("$.items[0].occurredAt").exists())
                .andExpect(jsonPath("$.items[0].eventType").value("SYSTEM"))
                .andExpect(jsonPath("$.items[0].actor").value(nullValue()))
                .andExpect(jsonPath("$.items[0].action").value("AUTO_RESOLVE"))
                .andExpect(jsonPath("$.items[0].source").value("reporting-service"))
                .andExpect(jsonPath("$.items[0].details").value("caseId=int-001"))
                .andExpect(jsonPath("$.items[0].recordHash").doesNotExist())
                .andExpect(jsonPath("$.items[0].recordSignature").doesNotExist())
                .andExpect(jsonPath("$.items[0].record_signature").doesNotExist())
                .andExpect(jsonPath("$..recordSignature").value(not(contains("sig-new"))));
    }

    private static RequestPostProcessor admin() {
        return jwt().jwt(token -> token.subject("admin-1"))
                .authorities(TokenRoles.fromRoleNames(List.of("ADMIN")));
    }

    private void save(
            Instant occurredAt,
            String eventType,
            String actor,
            String action,
            String source,
            String details,
            String hash,
            String signature) {
        AuditRecord record = new AuditRecord();
        record.setOccurredAt(occurredAt);
        record.setEventType(eventType);
        record.setActor(actor);
        record.setAction(action);
        record.setSource(source);
        record.setDetails(details);
        record.setRecordHash(hash);
        record.setRecordSignature(signature);
        auditRecordRepository.save(record);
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
