package com.reconiq.resolution.service;

import com.reconiq.resolution.api.dto.AnomalyFeatures;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class AnomalyScoringClientTest {

    @Test
    void postsCanonicalFeaturesAndReadsTheModelScore() throws IOException {
        AtomicReference<String> requestBody = new AtomicReference<>();

        HttpServer server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0), 0);

        server.createContext("/score", exchange -> {
            requestBody.set(new String(
                    exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8));

            byte[] response = """
                    {
                        "anomaly_score": 0.72,
                        "is_anomaly": true,
                        "escalate": true,
                        "reason": {"code": "TEST", "message": "Test"},
                        "threshold": {"field": "amount", "operator": ">", "value": 100}
                    }
                    """.getBytes(StandardCharsets.UTF_8);

            exchange.getResponseHeaders().set(
                    "Content-Type", "application/json");

            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });

        server.start();

        try {
            AnomalyScoringClient client = new AnomalyScoringClient(
                    "http://127.0.0.1:" + server.getAddress().getPort());

            Optional<BigDecimal> score = client.score(
                    new AnomalyFeatures(
                            "evt-test-001",
                            new BigDecimal("12.50"),
                            2,
                            new BigDecimal("1.25"),
                            1,
                            5,
                            "TRANSFER"
                    )
            );

            assertThat(score).contains(new BigDecimal("0.72"));

            assertThat(requestBody.get())
                    .contains("\"amount\":12.50")
                    .contains("\"velocity_10_steps\":2")
                    .contains("\"amount_zscore_10_steps\":1.25")
                    .contains("\"type\":\"TRANSFER\"")
                    .doesNotContain("destination_velocity_10_steps")
                    .doesNotContain("destination_transaction_count");

        } finally {
            server.stop(0);
        }
    }

    @Test
    void returnsEmptyWhenTheAnomalyServiceIsOffline() throws IOException {
        int unusedPort;

        try (java.net.ServerSocket socket =
                     new java.net.ServerSocket(0)) {
            unusedPort = socket.getLocalPort();
        }

        AnomalyScoringClient client = new AnomalyScoringClient(
                "http://127.0.0.1:" + unusedPort);

        Optional<BigDecimal> score = client.score(
                new AnomalyFeatures(
                        "evt-test-002",
                        new BigDecimal("12.50"),
                        1,
                        BigDecimal.ZERO,
                        0,
                        0,
                        "PAYMENT"
                )
        );

        assertThat(score).isEmpty();
    }
}
