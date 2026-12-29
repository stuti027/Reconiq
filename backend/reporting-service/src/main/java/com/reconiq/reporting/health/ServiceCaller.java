package com.reconiq.reporting.health;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * One GET to another service, with a time limit. Never throws: the result says what happened.
 * The body is read whatever the HTTP status (Phase 2 answers 503 for DEGRADED, Phase 4 for DOWN).
 */
@Component
public class ServiceCaller {

    /** What came back. {@code failure} is set when there was no HTTP answer at all. */
    public record Reply(int httpStatus, JsonNode json, String failure) {
        public boolean answered() {
            return failure == null;
        }
    }

    public static final String TIMEOUT = "TIMEOUT";
    public static final String CONNECTION_REFUSED = "CONNECTION_REFUSED";
    public static final String UNREACHABLE = "UNREACHABLE";

    private final ObjectMapper mapper;
    private final HttpClient client;
    private final Duration timeout;

    public ServiceCaller(ObjectMapper mapper, HealthSettings settings) {
        this.mapper = mapper;
        this.timeout = settings.timeout();
        this.client = HttpClient.newBuilder().connectTimeout(settings.timeout()).build();
    }

    public Reply get(String url) {
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(url)).timeout(timeout).GET().build();
        } catch (IllegalArgumentException e) {
            return new Reply(0, null, UNREACHABLE);
        }
        try {
            HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            return new Reply(response.statusCode(), parse(response.body()), null);
        } catch (HttpTimeoutException e) {
            // Covers both "couldn't connect in time" (HttpConnectTimeoutException) and "no answer in time".
            return new Reply(0, null, TIMEOUT);
        } catch (ConnectException e) {
            return new Reply(0, null, CONNECTION_REFUSED);
        } catch (IOException e) {
            return new Reply(0, null, UNREACHABLE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Reply(0, null, UNREACHABLE);
        }
    }

    /** null when the body is empty or not JSON. */
    private JsonNode parse(byte[] body) {
        if (body == null || body.length == 0) {
            return null;
        }
        try {
            return mapper.readTree(new String(body, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return null;
        }
    }
}
