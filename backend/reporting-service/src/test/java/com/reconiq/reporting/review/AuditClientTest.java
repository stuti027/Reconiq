package com.reconiq.reporting.review;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class AuditClientTest {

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
    void enabledAuditCallsSystemEventsExactlyOnce() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://127.0.0.1:8092/api/audit/system-events"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        AuditClient client = new AuditClient(builder.build(), true, "http://127.0.0.1:8092");
        client.recordSuccessfulReview("APPROVE", "int-001", "asha");

        server.verify();
    }
}
