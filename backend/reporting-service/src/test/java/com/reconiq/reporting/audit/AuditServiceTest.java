package com.reconiq.reporting.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.reconiq.reporting.common.BadRequestException;
import com.reconiq.reporting.common.ForbiddenException;
import com.reconiq.reporting.common.ReportingUser;
import com.reconiq.reporting.common.Role;
import com.reconiq.reporting.common.UpstreamException;
import com.sun.net.httpserver.HttpServer;

/** Part 7.3.1 backend, against a fake governance-service that answers like Person B's README (8.5, 8.6). */
class AuditServiceTest {

    private HttpServer server;
    private String base;
    private final List<String> calls = new CopyOnWriteArrayList<>();
    private final List<String> authHeaders = new CopyOnWriteArrayList<>();
    private final ObjectMapper mapper = new ObjectMapper();

    /** The fake answers every path with (status, body) chosen by the test from the request URI. */
    private void answer(Function<String, Map.Entry<Integer, String>> handler) {
        server.createContext("/", exchange -> {
            String uri = exchange.getRequestMethod() + " " + exchange.getRequestURI();
            calls.add(uri);
            authHeaders.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
            Map.Entry<Integer, String> reply = handler.apply(uri);
            byte[] bytes = reply.getValue().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(reply.getKey(), bytes.length == 0 ? -1 : bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
    }

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
        RequestContextHolder.resetRequestAttributes();
    }

    private AuditService service(String url, Role role) {
        return new AuditService(new GovernanceClient(url, mapper), () -> new ReportingUser("tester", role));
    }

    private static String page(int total, String... items) {
        return "{\"items\":[" + String.join(",", items) + "],\"page\":0,\"size\":100,\"total\":" + total
                + ",\"totalRecords\":" + total + ",\"totalPages\":1}";
    }

    private static String item(int id, String action, String occurredAt) {
        return "{\"id\":" + id + ",\"occurredAt\":\"" + occurredAt + "\",\"eventType\":\"USER\",\"actor\":\"asha\","
                + "\"action\":\"" + action + "\",\"source\":null,\"details\":\"case-" + id + "\"}";
    }

    @Test
    void onlyAdminsMayReadAndNothingIsCalledOtherwise() {
        answer(uri -> Map.entry(200, page(0)));
        for (Role role : List.of(Role.VIEWER, Role.REVIEWER)) {
            AuditService s = service(base, role);
            assertThatThrownBy(() -> s.records(Map.of())).isInstanceOf(ForbiddenException.class);
            assertThatThrownBy(s::verify).isInstanceOf(ForbiddenException.class);
            assertThatThrownBy(s::summary).isInstanceOf(ForbiddenException.class);
        }
        assertThat(calls).isEmpty();
    }

    @Test
    void recordsPassKnownFiltersEncodedAndDropTheRest() throws Exception {
        answer(uri -> Map.entry(200, page(1, item(12, "APPROVE", "2026-09-05T12:00:00Z"))));

        var body = service(base, Role.ADMIN).records(Map.of(
                "from", "2026-09-05T00:00:00Z", "actor", "asha k", "eventType", "USER", "size", "25",
                "evil", "x", "source", " "));

        assertThat(calls).hasSize(1);
        String call = calls.get(0);
        assertThat(call).startsWith("GET /api/admin/audit?");
        assertThat(call).contains("from=2026-09-05T00%3A00%3A00Z", "eventType=USER", "actor=asha+k", "size=25");
        assertThat(call).doesNotContain("evil", "source=");
        assertThat(body.path("items").get(0).path("id").asInt()).isEqualTo(12);
        assertThat(body.path("totalPages").asInt()).isEqualTo(1);
    }

    @Test
    void theUsersOwnTokenIsPassedOn() {
        answer(uri -> Map.entry(200, page(0)));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer admin-token");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        service(base, Role.ADMIN).records(Map.of());

        assertThat(authHeaders).containsExactly("Bearer admin-token");
    }

    @Test
    void governanceErrorsMapOntoTheContract() {
        answer(uri -> uri.contains("bad") ? Map.entry(400, "{\"error\":\"from must be before to\"}")
                : uri.contains("verify") ? Map.entry(401, "")
                : Map.entry(500, "oops"));
        AuditService s = service(base, Role.ADMIN);

        assertThatThrownBy(() -> s.records(Map.of("actor", "bad")))
                .isInstanceOf(BadRequestException.class).hasMessage("from must be before to");
        assertThatThrownBy(s::verify).isInstanceOfSatisfying(UpstreamException.class,
                e -> assertThat(e.status()).isEqualTo(HttpStatus.UNAUTHORIZED));
        assertThatThrownBy(() -> s.records(Map.of())).isInstanceOfSatisfying(UpstreamException.class,
                e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_GATEWAY));
    }

    @Test
    void aStoppedGovernanceServiceIs502() throws IOException {
        String closed;
        try (ServerSocket socket = new ServerSocket(0)) {
            closed = "http://127.0.0.1:" + socket.getLocalPort();
        }
        assertThatThrownBy(() -> service(closed, Role.ADMIN).verify()).isInstanceOfSatisfying(UpstreamException.class,
                e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_GATEWAY));
    }

    @Test
    void verifyPassesTheResultThrough() {
        answer(uri -> Map.entry(200, "{\"checked\":25,\"passed\":false,\"firstFailedId\":12}"));

        var result = service(base, Role.ADMIN).verify();

        assertThat(calls).containsExactly("POST /api/admin/audit/verify");
        assertThat(result.path("passed").asBoolean()).isFalse();
        assertThat(result.path("firstFailedId").asInt()).isEqualTo(12);
    }

    @Test
    void summaryCountsApprovalsAndRejectionsAcrossPages() {
        // 101 records: page 0 holds 100 (newest first), page 1 holds 1.
        StringBuilder first = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            if (i > 0) {
                first.append(',');
            }
            String action = i < 3 ? "APPROVE" : i < 5 ? "REJECT" : "LOGIN";
            first.append(item(200 - i, action, i == 0 ? "2026-12-14T05:00:00Z" : "2026-12-13T05:00:00Z"));
        }
        answer(uri -> uri.contains("page=0") ? Map.entry(200, page(101, first.toString()))
                : Map.entry(200, page(101, item(1, "APPROVE", "2026-12-01T05:00:00Z"))));

        Map<String, Object> s = service(base, Role.ADMIN).summary();

        assertThat(s).containsEntry("total", 101L).containsEntry("approvals", 4L).containsEntry("rejections", 2L)
                .containsEntry("countedRecords", 101L).containsEntry("lastOccurredAt", "2026-12-14T05:00:00Z");
        assertThat(calls).containsExactly("GET /api/admin/audit?page=0&size=100", "GET /api/admin/audit?page=1&size=100");
    }

    @Test
    void anEmptyTrailHasNoLastRecord() {
        answer(uri -> Map.entry(200, page(0)));
        assertThat(service(base, Role.ADMIN).summary()).containsEntry("total", 0L).containsEntry("lastOccurredAt", null);
    }
}
