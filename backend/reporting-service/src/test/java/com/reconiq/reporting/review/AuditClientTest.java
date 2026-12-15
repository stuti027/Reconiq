package com.reconiq.reporting.review;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class AuditClientTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void auditIsDisabledByDefaultAndDoesNotCallPhase8() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        AuditClient client = new AuditClient(builder.build(), false, "http://127.0.0.1:8092");

        assertThat(client.isEnabled()).isFalse();
        client.recordSuccessfulReview("APPROVE", "int-001", "asha");

        server.verify();
    }

    @Test
    void approveSendsActorPayloadAndTheAuthenticatedJwt() {
        expectReviewEvent("APPROVE", "int-001", "asha");
    }

    @Test
    void rejectSendsActorPayloadAndTheAuthenticatedJwt() {
        expectReviewEvent("REJECT", "int-002", "asha");
    }

    @Test
    void reopenSendsActorPayloadAndTheAuthenticatedJwt() {
        expectReviewEvent("REOPEN", "int-003", "asha");
    }

    @Test
    void actorIsTheAuthenticatedReviewerNamePassedByTheReviewFlow() {
        authenticate("reviewer-jwt-value", "asha");
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://127.0.0.1:8092/api/audit/system-events"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {"actor":"asha","action":"APPROVE","source":"reporting-service","details":"caseId=int-001; reviewer=asha"}
                        """))
                .andExpect(header("Authorization", "Bearer reviewer-jwt-value"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        AuditClient client = new AuditClient(builder.build(), true, "http://127.0.0.1:8092");
        client.recordSuccessfulReview("APPROVE", "int-001", "asha");

        server.verify();
    }

    @Test
    void auditFailureDoesNotThrowAfterASuccessfulReview() {
        authenticate("reviewer-jwt-value", "asha");
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://127.0.0.1:8092/api/audit/system-events"))
                .andRespond(withServerError());

        AuditClient client = new AuditClient(builder.build(), true, "http://127.0.0.1:8092");
        client.recordSuccessfulReview("APPROVE", "int-001", "asha");

        server.verify();
    }

    private static void expectReviewEvent(String action, String caseId, String reviewer) {
        authenticate("reviewer-jwt-value", reviewer);
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://127.0.0.1:8092/api/audit/system-events"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                        {"actor":"%s","action":"%s","source":"reporting-service","details":"caseId=%s; reviewer=%s"}
                        """.formatted(reviewer, action, caseId, reviewer)))
                .andExpect(header("Authorization", "Bearer reviewer-jwt-value"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        AuditClient client = new AuditClient(builder.build(), true, "http://127.0.0.1:8092");
        client.recordSuccessfulReview(action, caseId, reviewer);

        server.verify();
    }

    private static void authenticate(String tokenValue, String username) {
        Jwt jwt = Jwt.withTokenValue(tokenValue)
                .header("alg", "none")
                .subject("reviewer-1")
                .claim("preferred_username", username)
                .issuedAt(Instant.parse("2026-09-06T10:00:00Z"))
                .expiresAt(Instant.parse("2026-09-06T11:00:00Z"))
                .build();
        JwtAuthenticationToken authentication = new JwtAuthenticationToken(jwt, List.of());
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
}
