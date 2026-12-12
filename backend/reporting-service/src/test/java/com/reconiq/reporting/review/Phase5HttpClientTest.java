package com.reconiq.reporting.review;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reconiq.reporting.common.ConflictException;
import com.reconiq.reporting.common.UnprocessableException;

class Phase5HttpClientTest {

    private MockRestServiceServer server;
    private Phase5HttpClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new Phase5HttpClient(
                builder.build(),
                new ObjectMapper(),
                "http://127.0.0.1:8085",
                "/api/v1/workflows",
                "PENDING_REVIEW");
    }

    @Test
    void listUsesConfiguredPathAndPendingReviewState() {
        server.expect(requestTo("http://127.0.0.1:8085/api/v1/workflows?state=PENDING_REVIEW"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("[{\"caseId\":\"int-001\"}]", MediaType.APPLICATION_JSON));

        JsonNode body = client.listPendingReview();

        assertThat(body.isArray()).isTrue();
        assertThat(body.get(0).get("caseId").asText()).isEqualTo("int-001");
        server.verify();
    }

    @Test
    void missingListEndpointBecomesPhase5ListMissing() {
        server.expect(requestTo("http://127.0.0.1:8085/api/v1/workflows?state=PENDING_REVIEW"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> client.listPendingReview())
                .isInstanceOf(Phase5ListMissingException.class);
        server.verify();
    }

    @Test
    void conflictFromPhase5UsesAlreadyDecidedMessage() {
        server.expect(requestTo("http://127.0.0.1:8085/api/v1/workflows/int-001/approve"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.CONFLICT)
                        .body("{\"error\":\"Invalid transition\"}")
                        .contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.approve("int-001", Map.of("reviewerId", "asha")))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Already decided by someone else");
        server.verify();
    }

    @Test
    void validationErrorKeepsPhase5Message() {
        server.expect(requestTo("http://127.0.0.1:8085/api/v1/workflows/int-001/reject"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                        .body("{\"error\":\"notes: must not be blank\"}")
                        .contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.reject("int-001", Map.of("reviewerId", "asha")))
                .isInstanceOf(UnprocessableException.class)
                .hasMessage("notes: must not be blank");
        server.verify();
    }
}
