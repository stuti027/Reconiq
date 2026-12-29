package com.reconiq.reporting.health;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.reconiq.reporting.common.Available;
import com.sun.net.httpserver.HttpServer;

/**
 * Part 7.1.2 against fake services (the JDK's HttpServer) that answer like Phases 2, 4, 5 and 6 really do.
 * Done-when: with a service stopped, its row shows DOWN within 2 s and the other rows still load.
 */
class HealthServiceTest {

    /** A clock the test can move forward, to check the 10 s cache. */
    static final class MovableClock extends Clock {
        private Instant now = Instant.parse("2026-11-30T10:00:00Z");

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private HttpServer server;
    private String base;
    private final Map<String, AtomicInteger> hits = new ConcurrentHashMap<>();
    private final ObjectMapper mapper = new ObjectMapper();
    private final MovableClock clock = new MovableClock();

    private void answer(String path, int status, String body, long delayMs) {
        server.createContext(path, exchange -> {
            hits.computeIfAbsent(path, p -> new AtomicInteger()).incrementAndGet();
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            } catch (IOException ignored) {
                // the caller gave up (timeout test)
            }
        });
    }

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private static String closedPortUrl() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return "http://127.0.0.1:" + socket.getLocalPort();
        }
    }

    private HealthService service(String phase2, String phase4, String phase5) {
        return service(phase2, phase4, phase5, base + "/p6");
    }

    private HealthService service(String phase2, String phase4, String phase5, String phase6) {
        HealthSettings settings = new HealthSettings(phase2, phase4, phase5, phase6, Duration.ofSeconds(2), Duration.ofSeconds(10));
        return new HealthService(new ServiceCaller(mapper, settings), settings, clock);
    }

    private static ServiceHealth row(HealthResponse response, int phase) {
        return response.services().stream().filter(s -> s.phase() == phase).findFirst().orElseThrow();
    }

    @Test
    void readsTheBodyOn503SoDegradedIsNotMistakenForDown() throws Exception {
        answer("/p2/health", 503, "{\"mode\":\"full\",\"guard_tripped\":true,\"status\":\"DEGRADED\"}", 0);
        answer("/p4/health", 200, "{\"status\":\"DEGRADED\",\"reasons\":[\"1 results waiting for Phase 5 (limit 0)\"]}", 0);
        answer("/p5/actuator/health", 200, "{\"status\":\"UP\"}", 0);

        HealthResponse h = service(base + "/p2", base + "/p4", base + "/p5").health();

        assertThat(row(h, 2).status()).isEqualTo("DEGRADED");
        assertThat(row(h, 2).details().path("guard_tripped").asBoolean()).isTrue();
        assertThat(row(h, 4).status()).isEqualTo("DEGRADED");
        assertThat(row(h, 4).reason()).isEqualTo("1 results waiting for Phase 5 (limit 0)");
        assertThat(row(h, 5).status()).isEqualTo("UP");
        assertThat(row(h, 5).reason()).isNull();
    }

    @Test
    void listsAllSixPhasesInOrderWithFixedRowsForPhases1And3() throws Exception {
        answer("/p2/health", 200, "{\"status\":\"UP\"}", 0);
        answer("/p4/health", 503, "{\"status\":\"DOWN\",\"database\":{\"status\":\"DOWN\"}}", 0);
        answer("/p5/actuator/health", 503, "{\"status\":\"DOWN\"}", 0);
        answer("/p6/health", 200, "{\"status\":\"UP\",\"model_load_status\":\"loaded\",\"threshold\":0.7}", 0);

        HealthResponse h = service(base + "/p2", base + "/p4", base + "/p5").health();

        assertThat(h.services()).extracting(ServiceHealth::phase).containsExactly(1, 2, 3, 4, 5, 6);
        assertThat(row(h, 1).status()).isEqualTo("UNKNOWN");
        assertThat(row(h, 1).reason()).isEqualTo("NO_HEALTH_ENDPOINT");
        assertThat(row(h, 3).reason()).isEqualTo("NO_HEALTH_ENDPOINT");
        assertThat(row(h, 6).status()).isEqualTo("UP");
        assertThat(row(h, 6).details().path("threshold").asDouble()).isEqualTo(0.7);
        assertThat(row(h, 4).status()).isEqualTo("DOWN");
        assertThat(row(h, 5).status()).isEqualTo("DOWN");
        assertThat(h.cacheSeconds()).isEqualTo(10);
    }

    @Test
    void aStoppedServiceIsDownAndTheOthersStillLoad() throws Exception {
        answer("/p4/health", 200, "{\"status\":\"UP\"}", 0);
        answer("/p5/actuator/health", 200, "{\"status\":\"UP\"}", 0);

        long start = System.nanoTime();
        HealthResponse h = service(closedPortUrl(), base + "/p4", base + "/p5").health();
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        assertThat(row(h, 2).status()).isEqualTo("DOWN");
        assertThat(row(h, 2).reason()).isEqualTo("CONNECTION_REFUSED");
        assertThat(row(h, 4).status()).isEqualTo("UP");
        assertThat(row(h, 5).status()).isEqualTo("UP");
        assertThat(elapsedMs).isLessThan(2000);
    }

    @Test
    void aSlowServiceTimesOutAfterTwoSecondsWithoutDelayingTheOthers() throws Exception {
        answer("/p2/health", 200, "{\"status\":\"UP\"}", 0);
        answer("/p4/health", 200, "{\"status\":\"UP\"}", 0);
        answer("/p5/actuator/health", 200, "{\"status\":\"UP\"}", 4000);

        long start = System.nanoTime();
        HealthResponse h = service(base + "/p2", base + "/p4", base + "/p5").health();
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        assertThat(row(h, 5).status()).isEqualTo("DOWN");
        assertThat(row(h, 5).reason()).isEqualTo("TIMEOUT");
        assertThat(row(h, 2).status()).isEqualTo("UP");
        // All of them are called at the same time: the whole list takes about 2 s, not 2 s each.
        assertThat(elapsedMs).isBetween(1900L, 3000L);
    }

    @Test
    void unreadableAnswersAreBadResponse() throws Exception {
        answer("/p2/health", 200, "OK", 0);
        answer("/p4/health", 500, "<html>error</html>", 0);
        answer("/p5/actuator/health", 200, "{\"something\":\"else\"}", 0);

        HealthResponse h = service(base + "/p2", base + "/p4", base + "/p5").health();

        assertThat(List.of(row(h, 2).status(), row(h, 2).reason())).containsExactly("UNKNOWN", "BAD_RESPONSE");
        assertThat(List.of(row(h, 4).status(), row(h, 4).reason())).containsExactly("DOWN", "BAD_RESPONSE");
        assertThat(List.of(row(h, 5).status(), row(h, 5).reason())).containsExactly("UNKNOWN", "BAD_RESPONSE");
    }

    @Test
    void answersAreKeptForTenSeconds() throws Exception {
        answer("/p2/health", 200, "{\"status\":\"UP\"}", 0);
        answer("/p4/health", 200, "{\"status\":\"UP\"}", 0);
        answer("/p5/actuator/health", 200, "{\"status\":\"UP\"}", 0);
        HealthService service = service(base + "/p2", base + "/p4", base + "/p5");

        service.health();
        clock.advance(Duration.ofSeconds(9));
        service.health();
        assertThat(hits.get("/p2/health").get()).isEqualTo(1);

        clock.advance(Duration.ofSeconds(2));
        service.health();
        assertThat(hits.get("/p2/health").get()).isEqualTo(2);
    }

    @Test
    void runtimeCountersPassThroughAndMarkAStoppedServiceUnavailable() throws Exception {
        answer("/p2/metrics", 200, "{\"events_in\":197,\"rejected_by_reason\":{}}", 0);

        Map<String, Object> body = service(base + "/p2", closedPortUrl(), base + "/p5").runtimeCounters();
        Map<?, ?> json = mapper.readValue(new ObjectMapper().writeValueAsString(body), Map.class);

        assertThat(json.get("phase2")).isEqualTo(Map.of("scope", "since_restart",
                "metrics", Map.of("events_in", 197, "rejected_by_reason", Map.of())));
        assertThat(json.get("phase4")).isEqualTo(Map.of("available", false, "reason", "SERVICE_DOWN"));
        assertThat(body.get("phase4")).isInstanceOf(Available.class);
    }
}
