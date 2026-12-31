package com.reconiq.reporting.health;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.springframework.stereotype.Service;

import jakarta.annotation.PreDestroy;

import com.fasterxml.jackson.databind.JsonNode;
import com.reconiq.reporting.common.Available;
import com.reconiq.reporting.common.UnavailableReason;

/**
 * Page 1 health list and runtime counters (part 7.1.2).
 *
 * Health: Phases 2, 4, 5 and 6 are called at the same time, each with a 2 s limit, and the whole list is kept for 10 s
 * so dashboard polling doesn't hit the services on every request. Phases 1 and 3 have no health endpoint.
 */
@Service
public class HealthService {

    private record Cached(Instant at, HealthResponse value) {
    }

    private final ServiceCaller caller;
    private final HealthSettings settings;
    private final ExecutorService executor;
    private final Clock clock;
    private Cached cached;

    public HealthService(ServiceCaller caller, HealthSettings settings, Clock healthClock) {
        this.caller = caller;
        this.settings = settings;
        this.clock = healthClock;
        // Own small pool: the services are called at the same time, so one slow service doesn't delay the others.
        this.executor = Executors.newFixedThreadPool(6, runnable -> {
            Thread thread = new Thread(runnable, "health-probe");
            thread.setDaemon(true);
            return thread;
        });
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    /** synchronized: requests arriving together while the cache is stale trigger one round of calls, not several. */
    public synchronized HealthResponse health() {
        Instant now = clock.instant();
        if (cached != null && now.isBefore(cached.at().plus(settings.cacheFor()))) {
            return cached.value();
        }
        Instant checkedAt = now.truncatedTo(ChronoUnit.SECONDS);

        CompletableFuture<ServiceHealth> phase2 = probe(2, "normalization-service", settings.phase2Url() + "/health", checkedAt);
        CompletableFuture<ServiceHealth> phase4 = probe(4, "ai-service", settings.phase4Url() + "/health", checkedAt);
        CompletableFuture<ServiceHealth> phase5 = probe(5, "resolution-service", settings.phase5Url() + "/actuator/health", checkedAt);
        CompletableFuture<ServiceHealth> phase6 = probe(6, "anomaly-service", settings.phase6Url() + "/health", checkedAt);

        List<ServiceHealth> services = new ArrayList<>();
        services.add(portCheck(1, "ingestion", "PHASE1_ADDRESS", checkedAt));
        services.add(phase2.join());
        services.add(portCheck(3, "reconciliation-service", "PHASE3_ADDRESS", checkedAt));
        services.add(phase4.join());
        services.add(phase5.join());
        services.add(phase6.join());

        HealthResponse response = new HealthResponse(List.copyOf(services), settings.cacheFor().toSeconds());
        cached = new Cached(now, response);
        return response;
    }

    /**
     * Passes through Phase 2's and Phase 4's /metrics. Phase 2's counters live in memory (reset on restart);
     * Phase 4's are mostly read from its database (only worker_since_start is in memory). Not cached.
     */
    public Map<String, Object> runtimeCounters() {
        CompletableFuture<Available<Map<String, Object>>> phase2 =
                CompletableFuture.supplyAsync(() -> counters(settings.phase2Url() + "/metrics", "since_restart"), executor);
        CompletableFuture<Available<Map<String, Object>>> phase4 =
                CompletableFuture.supplyAsync(() -> counters(settings.phase4Url() + "/metrics", "mostly_stored"), executor);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("phase2", phase2.join());
        body.put("phase4", phase4.join());
        return body;
    }

    private CompletableFuture<ServiceHealth> probe(int phase, String name, String url, Instant checkedAt) {
        return CompletableFuture.supplyAsync(() -> toHealth(phase, name, caller.get(url), checkedAt), executor);
    }

    /** Turns one reply into a health row. The status comes from the body, not from the HTTP code. */
    static ServiceHealth toHealth(int phase, String name, ServiceCaller.Reply reply, Instant checkedAt) {
        if (!reply.answered()) {
            return new ServiceHealth(phase, name, ServiceHealth.DOWN, reply.failure(), checkedAt, null);
        }
        JsonNode json = reply.json();
        String bodyStatus = json != null && json.path("status").isTextual() ? json.path("status").asText() : null;
        String status = switch (bodyStatus == null ? "" : bodyStatus) {
            case "UP" -> ServiceHealth.UP;
            case "DEGRADED" -> ServiceHealth.DEGRADED;
            case "DOWN", "OUT_OF_SERVICE" -> ServiceHealth.DOWN;
            default -> null;
        };
        if (status == null) {
            // No usable status: a 2xx we can't read is UNKNOWN; an error code we can't read is DOWN.
            boolean success = reply.httpStatus() >= 200 && reply.httpStatus() < 300;
            return new ServiceHealth(phase, name, success ? ServiceHealth.UNKNOWN : ServiceHealth.DOWN,
                    ServiceHealth.BAD_RESPONSE, checkedAt, json);
        }
        return new ServiceHealth(phase, name, status, reasons(json), checkedAt, json);
    }

    /** Phase 4 explains DEGRADED in a "reasons" list; other services give none. */
    private static String reasons(JsonNode json) {
        JsonNode list = json.path("reasons");
        if (!list.isArray() || list.isEmpty()) {
            return null;
        }
        List<String> parts = new ArrayList<>();
        list.forEach(item -> parts.add(item.asText()));
        return String.join("; ", parts);
    }

    private Available<Map<String, Object>> counters(String url, String scope) {
        ServiceCaller.Reply reply = caller.get(url);
        boolean ok = reply.answered() && reply.httpStatus() >= 200 && reply.httpStatus() < 300
                && reply.json() != null && reply.json().isObject();
        if (!ok) {
            return Available.unavailable(UnavailableReason.SERVICE_DOWN);
        }
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("scope", scope);
        entry.put("metrics", reply.json());
        return Available.of(entry);
    }

    /**
     * Phases 1 and 3 have no health endpoint. When their host:port is set, UP means the process is running and accepts
     * a connection, nothing more.
     */
    private static ServiceHealth portCheck(int phase, String name, String variable, Instant checkedAt) {
        String address = System.getenv(variable);
        if (address == null || address.isBlank()) {
            return fixed(phase, name, ServiceHealth.UNKNOWN, ServiceHealth.NO_HEALTH_ENDPOINT, checkedAt);
        }
        String[] parts = address.split(":");
        try (java.net.Socket socket = new java.net.Socket()) {
            socket.connect(new java.net.InetSocketAddress(parts[0], Integer.parseInt(parts[1])), 1000);
            return fixed(phase, name, ServiceHealth.UP, null, checkedAt);
        } catch (java.io.IOException e) {
            return fixed(phase, name, ServiceHealth.DOWN, "CONNECTION_REFUSED", checkedAt);
        }
    }

    private static ServiceHealth fixed(int phase, String name, String status, String reason, Instant checkedAt) {
        return new ServiceHealth(phase, name, status, reason, checkedAt, null);
    }
}
