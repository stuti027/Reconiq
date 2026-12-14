package com.reconiq.reporting.audit;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reconiq.reporting.common.UpstreamException;

/**
 * Calls Person B's governance-service (Phase 8, port 8092) for the audit trail. The browser's own
 * {@code Authorization} header is passed on unchanged, so governance-service makes its own ADMIN check on the real
 * user's token. Nothing is cached: audit data must be current.
 */
@Component
public class GovernanceClient {

    /** What governance-service answered: its status and its JSON body (null if the body wasn't JSON). */
    public record Reply(int status, JsonNode body) {
    }

    static final Duration TIMEOUT = Duration.ofSeconds(5);

    private final String baseUrl;
    private final ObjectMapper mapper;
    private final HttpClient client;

    public GovernanceClient(@Value("${reporting.services.phase8-url:http://127.0.0.1:8092}") String baseUrl,
            ObjectMapper mapper) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.mapper = mapper;
        this.client = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    }

    /** {@code pathAndQuery} starts with "/" and is already URL-encoded. */
    public Reply get(String pathAndQuery) {
        return send(HttpRequest.newBuilder(URI.create(baseUrl + pathAndQuery)).GET());
    }

    public Reply post(String path) {
        return send(HttpRequest.newBuilder(URI.create(baseUrl + path)).POST(HttpRequest.BodyPublishers.noBody()));
    }

    private Reply send(HttpRequest.Builder builder) {
        builder.timeout(TIMEOUT).header("Accept", "application/json");
        String authorization = incomingAuthorization();
        if (authorization != null) {
            builder.header("Authorization", authorization);
        }
        try {
            HttpResponse<byte[]> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
            return new Reply(response.statusCode(), parse(response.body()));
        } catch (HttpTimeoutException e) {
            throw new UpstreamException(HttpStatus.GATEWAY_TIMEOUT, "The governance service didn't answer in time");
        } catch (ConnectException e) {
            throw new UpstreamException(HttpStatus.BAD_GATEWAY, "The governance service isn't running");
        } catch (IOException e) {
            throw new UpstreamException(HttpStatus.BAD_GATEWAY, "The governance service couldn't be reached");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UpstreamException(HttpStatus.BAD_GATEWAY, "The governance service call was interrupted");
        }
    }

    private static String incomingAuthorization() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return attributes.getRequest().getHeader("Authorization");
        }
        return null;
    }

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
