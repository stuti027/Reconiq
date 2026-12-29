package com.reconiq.reconciliation.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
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
@Import({AuditIntegrityCorrectnessTest.OAuthTestConfig.class, AuditTestCheckpoint.class})
class AuditIntegrityCorrectnessTest {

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
    private AuditService auditService;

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
    void createdPersistedAndReloadedRecordVerifies() throws Exception {
        AuditRecord saved = auditService.recordUserAction("asha", "APPROVE");
        Long id = saved.getId();
        String storedHash = saved.getRecordHash();
        entityManager.clear();

        AuditRecord reloaded = auditRecordRepository.findById(id).orElseThrow();
        assertEquals(storedHash, reloaded.getRecordHash());
        assertEquals(0, reloaded.getOccurredAt().getNano() % 1000);
        assertEquals(storedHash, AuditRecordHasher.createHash(reloaded));
        assertTrue(auditService.isRecordIntact(reloaded));

        mockMvc.perform(post("/api/admin/audit/verify").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checked").value(1))
                .andExpect(jsonPath("$.passed").value(true))
                .andExpect(jsonPath("$.firstFailedId").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void recordStillVerifiesAfterSignerIsReconstructedWithTheSamePersistentKey() throws Exception {
        AuditRecord saved = auditService.recordSystemEvent(null, "MATCH_FAILED", "PHASE_3", "transaction TXN00006");
        Long id = saved.getId();
        entityManager.clear();

        AuditRecord reloaded = auditRecordRepository.findById(id).orElseThrow();
        AuditRecordSigner reconstructed = new AuditRecordSigner(AuditSigningKeyLoader.load(
                "",
                "",
                AuditSigningTestKeys.privateKeyPath().toString(),
                AuditSigningTestKeys.publicKeyPath().toString()));
        AuditRecordSigner reconstructedAgain = new AuditRecordSigner(AuditSigningKeyLoader.load(
                Files.readString(AuditSigningTestKeys.privateKeyPath()),
                Files.readString(AuditSigningTestKeys.publicKeyPath()),
                "",
                ""));

        assertTrue(reconstructed.verify(reloaded.getRecordHash(), reloaded.getRecordSignature()));
        assertTrue(reconstructedAgain.verify(reloaded.getRecordHash(), reloaded.getRecordSignature()));
        assertTrue(auditRecordSigner.verify(reloaded.getRecordHash(), reloaded.getRecordSignature()));
        assertTrue(auditService.isRecordIntact(reloaded));

        AuditRecordSigner otherKey = new AuditRecordSigner(AuditSigningKeyLoader.load(
                "",
                "",
                AuditSigningTestKeys.otherPrivateKeyPath().toString(),
                ""));
        assertFalse(otherKey.verify(reloaded.getRecordHash(), reloaded.getRecordSignature()));
    }

    @Test
    void modifiedBusinessFieldFailsVerification() throws Exception {
        AuditRecord saved = auditService.recordUserAction("asha", "APPROVE");
        jdbcTemplate.update("update audit_records set action = ? where id = ?", "REJECT", saved.getId());
        entityManager.clear();

        AuditRecord reloaded = auditRecordRepository.findById(saved.getId()).orElseThrow();
        assertFalse(auditService.isRecordIntact(reloaded));

        mockMvc.perform(post("/api/admin/audit/verify").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.passed").value(false))
                .andExpect(jsonPath("$.firstFailedId").value(saved.getId().intValue()));
    }

    @Test
    void modifiedSignatureFailsVerification() throws Exception {
        AuditRecord saved = auditService.recordUserAction("asha", "APPROVE");
        jdbcTemplate.update(
                "update audit_records set record_signature = ? where id = ?",
                "not-the-original-signature",
                saved.getId());
        entityManager.clear();

        AuditRecord reloaded = auditRecordRepository.findById(saved.getId()).orElseThrow();
        assertFalse(auditService.isRecordIntact(reloaded));

        mockMvc.perform(post("/api/admin/audit/verify").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.passed").value(false))
                .andExpect(jsonPath("$.firstFailedId").value(saved.getId().intValue()));
    }

    @Test
    void existingValidRecordsAreNotInvalidatedByTimestampCanonicalization() throws Exception {
        assertHistoricalHash(Instant.parse("2026-09-06T10:00:00Z"));
        assertHistoricalHash(Instant.parse("2026-09-06T10:00:00.123Z"));
        assertHistoricalHash(Instant.parse("2026-09-06T10:00:00.123456Z"));

        AuditRecord wholeSecond = persistHistorical("LOGIN", Instant.parse("2026-09-06T10:00:00Z"));
        AuditRecord millis = persistHistorical("APPROVE", Instant.parse("2026-09-06T10:00:00.123Z"));
        AuditRecord micros = persistHistorical("REJECT", Instant.parse("2026-09-06T10:00:00.123456Z"));
        entityManager.clear();

        assertStillValid(wholeSecond);
        assertStillValid(millis);
        assertStillValid(micros);

        checkpoint.startFromStoredRecords(checkpointFolder);
        mockMvc.perform(post("/api/admin/audit/verify").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checked").value(3))
                .andExpect(jsonPath("$.passed").value(true))
                .andExpect(jsonPath("$.firstFailedId").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void nanosecondTimestampIsHashedAtThePrecisionTheDatabaseStores() {
        Instant nanos = Instant.parse("2026-09-06T10:00:00.123456789Z");
        AuditRecord record = sample("APPROVE", nanos);
        record.setOccurredAt(record.getOccurredAt().truncatedTo(ChronoUnit.MICROS));

        assertEquals("2026-09-06T10:00:00.123456Z", record.getOccurredAt().toString());
        assertEquals(AuditRecordHasher.createHash(sample("APPROVE", record.getOccurredAt())),
                AuditRecordHasher.createHash(record));
    }

    @Test
    void missingSigningKeyConfigurationFailsClearly() {
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> AuditSigningKeyLoader.load("", "", "", ""));
        assertTrue(exception.getMessage().contains("Audit signing key is not configured"));
        assertTrue(exception.getMessage().contains("A new signing key is not generated at startup"));
    }

    @Test
    void invalidSigningKeyConfigurationFailsClearly() {
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> AuditSigningKeyLoader.load("not-a-valid-private-key", "", "", ""));
        assertEquals("Audit signing private key is invalid", exception.getMessage());
    }

    @Test
    void missingSigningKeyFileFailsClearly() {
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> AuditSigningKeyLoader.load("", "", "missing-audit-signing-private.pem", ""));
        assertTrue(exception.getMessage().contains("Audit signing private key file was not found"));
    }

    private void assertStillValid(AuditRecord saved) {
        AuditRecord reloaded = auditRecordRepository.findById(saved.getId()).orElseThrow();
        assertEquals(saved.getRecordHash(), reloaded.getRecordHash());
        assertEquals(saved.getRecordHash(), AuditRecordHasher.createHash(reloaded));
        assertTrue(auditService.isRecordIntact(reloaded));
    }

    private AuditRecord persistHistorical(String action, Instant occurredAt) {
        AuditRecord record = sample(action, occurredAt);
        String historicalHash = historicalHash(record);
        assertEquals(historicalHash, AuditRecordHasher.createHash(record));
        record.setRecordHash(historicalHash);
        record.setRecordSignature(auditRecordSigner.signHash(historicalHash));
        return auditRecordRepository.saveAndFlush(record);
    }

    private static void assertHistoricalHash(Instant occurredAt) {
        AuditRecord record = sample("GET /api/auth/me", occurredAt);
        assertEquals(historicalHash(record), AuditRecordHasher.createHash(record));
    }

    private static AuditRecord sample(String action, Instant occurredAt) {
        AuditRecord record = new AuditRecord();
        record.setOccurredAt(occurredAt);
        record.setEventType("USER");
        record.setActor("user-1");
        record.setAction(action);
        record.setSource(null);
        record.setDetails(null);
        return record;
    }

    private static String historicalHash(AuditRecord record) {
        String payload = record.getOccurredAt().toString()
                + "|"
                + record.getEventType()
                + "|"
                + record.getActor()
                + "|"
                + record.getAction()
                + "|"
                + "|"
                + "";
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(payload.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte value : hashed) {
                String part = Integer.toHexString(0xff & value);
                if (part.length() == 1) {
                    hex.append('0');
                }
                hex.append(part);
            }
            return hex.toString();
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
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
