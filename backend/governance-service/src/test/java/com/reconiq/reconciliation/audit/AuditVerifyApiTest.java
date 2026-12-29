package com.reconiq.reconciliation.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.reconiq.reconciliation.security.TokenRoles;

import jakarta.persistence.EntityManager;

@SpringBootTest
@AutoConfigureMockMvc
@Import({AuditVerifyApiTest.OAuthTestConfig.class, AuditTestCheckpoint.class})
class AuditVerifyApiTest {

    private static Path checkpointFolder;

    @DynamicPropertySource
    static void checkpoint(DynamicPropertyRegistry registry) {
        checkpointFolder = AuditTestCheckpoint.useNewFolder(registry);
    }

    @Autowired
    private AuditTestCheckpoint checkpoint;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AuditRecordSigner auditRecordSigner;

    @Autowired
    private AuditRecordRepository auditRecordRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @BeforeEach
    void clear() {
        checkpoint.startNewTrail(checkpointFolder);
    }

    @Test
    void adminCanCallTheVerificationEndpoint() throws Exception {
        persistIntact("asha", "APPROVE");

        checkpoint.startFromStoredRecords(checkpointFolder);
        mockMvc.perform(post("/api/admin/audit/verify").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checked").value(1))
                .andExpect(jsonPath("$.passed").value(true))
                .andExpect(jsonPath("$.firstFailedId").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void reviewerReceivesForbidden() throws Exception {
        mockMvc.perform(post("/api/admin/audit/verify")
                        .with(jwt().authorities(TokenRoles.fromRoleNames(List.of("REVIEWER")))))
                .andExpect(status().isForbidden());
    }

    @Test
    void unauthenticatedRequestIsUnauthorized() throws Exception {
        mockMvc.perform(post("/api/admin/audit/verify").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void allValidRecordsPassVerification() throws Exception {
        persistIntact("asha", "LOGIN");
        persistIntact("ravi", "APPROVE");
        persistIntact("asha", "REJECT");

        checkpoint.startFromStoredRecords(checkpointFolder);
        mockMvc.perform(post("/api/admin/audit/verify").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checked").value(3))
                .andExpect(jsonPath("$.passed").value(true))
                .andExpect(jsonPath("$.firstFailedId").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void modifiedRecordHashIsDetected() throws Exception {
        AuditRecord saved = persistIntact("asha", "APPROVE");
        jdbcTemplate.update(
                "update audit_records set record_hash = ? where id = ?",
                "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                saved.getId());
        entityManager.clear();

        mockMvc.perform(post("/api/admin/audit/verify").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checked").value(1))
                .andExpect(jsonPath("$.passed").value(false))
                .andExpect(jsonPath("$.firstFailedId").value(saved.getId().intValue()));
    }

    @Test
    void modifiedSignatureIsDetected() throws Exception {
        AuditRecord saved = persistIntact("asha", "APPROVE");
        jdbcTemplate.update(
                "update audit_records set record_signature = ? where id = ?",
                "not-the-original-signature",
                saved.getId());
        entityManager.clear();

        mockMvc.perform(post("/api/admin/audit/verify").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.passed").value(false))
                .andExpect(jsonPath("$.firstFailedId").value(saved.getId().intValue()));
    }

    @Test
    void editedBusinessDataIsDetected() throws Exception {
        AuditRecord saved = persistIntact("asha", "APPROVE");
        jdbcTemplate.update("update audit_records set action = ? where id = ?", "REJECT", saved.getId());
        entityManager.clear();

        mockMvc.perform(post("/api/admin/audit/verify").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checked").value(1))
                .andExpect(jsonPath("$.passed").value(false))
                .andExpect(jsonPath("$.firstFailedId").value(saved.getId().intValue()));
    }

    @Test
    void firstFailedIdIdentifiesTheCorrectRecord() throws Exception {
        persistIntact("asha", "LOGIN");
        AuditRecord tampered = persistIntact("ravi", "APPROVE");
        persistIntact("asha", "REJECT");
        jdbcTemplate.update("update audit_records set action = ? where id = ?", "TAMPERED", tampered.getId());
        entityManager.clear();

        mockMvc.perform(post("/api/admin/audit/verify").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checked").value(3))
                .andExpect(jsonPath("$.passed").value(false))
                .andExpect(jsonPath("$.firstFailedId").value(tampered.getId().intValue()));
    }

    @Test
    void multipleFailuresReportTheFirstFailedRecordById() throws Exception {
        AuditRecord first = persistIntact("asha", "LOGIN");
        AuditRecord second = persistIntact("ravi", "APPROVE");
        AuditRecord third = persistIntact("asha", "REJECT");
        jdbcTemplate.update("update audit_records set action = ? where id = ?", "TAMPERED", third.getId());
        jdbcTemplate.update(
                "update audit_records set record_signature = ? where id = ?",
                "broken-signature",
                second.getId());
        entityManager.clear();

        mockMvc.perform(post("/api/admin/audit/verify").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checked").value(3))
                .andExpect(jsonPath("$.passed").value(false))
                .andExpect(jsonPath("$.firstFailedId").value(second.getId().intValue()));

        assertEquals(first.getId() < second.getId(), true);
    }

    @Test
    void emptyAuditTablePassesWithZeroChecked() throws Exception {
        mockMvc.perform(post("/api/admin/audit/verify").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checked").value(0))
                .andExpect(jsonPath("$.passed").value(true))
                .andExpect(jsonPath("$.firstFailedId").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void verificationDoesNotModifyStoredRecords() throws Exception {
        AuditRecord saved = persistIntact("asha", "APPROVE");
        String hash = saved.getRecordHash();
        String signature = saved.getRecordSignature();
        String action = saved.getAction();

        checkpoint.startFromStoredRecords(checkpointFolder);
        mockMvc.perform(post("/api/admin/audit/verify").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.passed").value(true));

        entityManager.clear();
        AuditRecord reloaded = auditRecordRepository.findById(saved.getId()).orElseThrow();
        assertEquals(hash, reloaded.getRecordHash());
        assertEquals(signature, reloaded.getRecordSignature());
        assertEquals(action, reloaded.getAction());
        assertEquals("asha", reloaded.getActor());
    }

    @Test
    void verificationDoesNotCreateAdditionalAuditRecords() throws Exception {
        persistIntact("asha", "APPROVE");
        long before = auditRecordRepository.count();

        mockMvc.perform(post("/api/admin/audit/verify").with(admin()))
                .andExpect(status().isOk());

        assertEquals(before, auditRecordRepository.count());
        List<String> actions = new ArrayList<>();
        auditRecordRepository.findAll().forEach(record -> actions.add(record.getAction()));
        assertEquals(List.of("APPROVE"), actions);
    }

    /**
     * Persist a record whose timestamp survives the database round trip.
     * Instant.now() nanoseconds are truncated by timestamp columns, which changes Instant.toString()
     * and therefore the hash input used by AuditRecordHasher.
     */
    private AuditRecord persistIntact(String actor, String action) {
        AuditRecord record = new AuditRecord();
        record.setOccurredAt(Instant.now().truncatedTo(ChronoUnit.MICROS));
        record.setEventType("USER");
        record.setActor(actor);
        record.setAction(action);
        record.setRecordHash(AuditRecordHasher.createHash(record));
        record.setRecordSignature(auditRecordSigner.signHash(record.getRecordHash()));
        AuditRecord saved = auditRecordRepository.saveAndFlush(record);
        entityManager.clear();
        return saved;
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
