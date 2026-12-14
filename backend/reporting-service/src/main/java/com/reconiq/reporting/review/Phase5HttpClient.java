package com.reconiq.reporting.review;

import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriUtils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reconiq.reporting.common.ConflictException;
import com.reconiq.reporting.common.NotFoundException;
import com.reconiq.reporting.common.UnprocessableException;
import com.reconiq.reporting.common.UpstreamException;

/** Calls Phase 5 using the configured base URL and list path. */
@Component
public class Phase5HttpClient implements Phase5Client {

    private final RestClient restClient;
    private final ObjectMapper mapper;
    private final String phase5Url;
    private final String listPath;
    private final String listState;

    public Phase5HttpClient(
            RestClient reportingRestClient,
            ObjectMapper mapper,
            @Value("${reporting.services.phase5-url}") String phase5Url,
            @Value("${reporting.phase5.list-path:/api/v1/workflows}") String listPath,
            @Value("${reporting.phase5.list-state:PENDING_REVIEW}") String listState) {
        this.restClient = reportingRestClient;
        this.mapper = mapper;
        this.phase5Url = trimTrailingSlash(phase5Url);
        this.listPath = listPath;
        this.listState = listState;
    }

    @Override
    public JsonNode listPendingReview() {
        if (listPath == null || listPath.isBlank()) {
            throw new Phase5ListMissingException();
        }
        String path = listPath.startsWith("/") ? listPath : "/" + listPath;
        String separator = path.contains("?") ? "&" : "?";
        URI uri = URI.create(phase5Url + path + separator + "state="
                + UriUtils.encodeQueryParam(listState, StandardCharsets.UTF_8));
        try {
            return restClient.get()
                    .uri(uri)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            if (status == 404 || status == 405 || status == 501) {
                throw new Phase5ListMissingException();
            }
            throw translate(e);
        } catch (ResourceAccessException e) {
            throw translateAccess(e);
        }
    }

    @Override
    public JsonNode history(String caseId) {
        return get("/api/v1/workflows/" + encode(caseId) + "/history");
    }

    @Override
    public JsonNode approve(String caseId, Map<String, Object> body) {
        return post("/api/v1/workflows/" + encode(caseId) + "/approve", body);
    }

    @Override
    public JsonNode reject(String caseId, Map<String, Object> body) {
        return post("/api/v1/workflows/" + encode(caseId) + "/reject", body);
    }

    @Override
    public JsonNode reopen(String caseId, Map<String, Object> body) {
        return post("/api/v1/workflows/" + encode(caseId) + "/reopen", body);
    }

    private JsonNode get(String path) {
        try {
            return restClient.get()
                    .uri(URI.create(phase5Url + path))
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            throw translate(e);
        } catch (ResourceAccessException e) {
            throw translateAccess(e);
        }
    }

    private JsonNode post(String path, Map<String, Object> body) {
        try {
            return restClient.post()
                    .uri(URI.create(phase5Url + path))
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            throw translate(e);
        } catch (ResourceAccessException e) {
            throw translateAccess(e);
        }
    }

    private RuntimeException translate(RestClientResponseException e) {
        int status = e.getStatusCode().value();
        String message = upstreamMessage(e);
        if (status == 409) {
            return new ConflictException("Already decided by someone else");
        }
        if (status == 422) {
            return new UnprocessableException(message == null || message.isBlank()
                    ? "Phase 5 rejected the input"
                    : message);
        }
        if (status == 404) {
            return new NotFoundException(message == null || message.isBlank()
                    ? "No workflow for that case id"
                    : message);
        }
        return new UpstreamException(HttpStatus.BAD_GATEWAY, "Phase 5 answered with an error");
    }

    private static RuntimeException translateAccess(ResourceAccessException e) {
        if (timedOut(e)) {
            return new UpstreamException(HttpStatus.GATEWAY_TIMEOUT, "Phase 5 did not answer in time");
        }
        return new UpstreamException(HttpStatus.BAD_GATEWAY, "Phase 5 answered with an error");
    }

    private String upstreamMessage(RestClientResponseException e) {
        String body = e.getResponseBodyAsString();
        if (body == null || body.isBlank()) {
            return e.getStatusText();
        }
        try {
            JsonNode node = mapper.readTree(body);
            if (node.hasNonNull("error")) {
                return node.get("error").asText();
            }
            if (node.hasNonNull("message")) {
                return node.get("message").asText();
            }
        } catch (Exception ignored) {
            // Fall through to the raw body when Phase 5 did not send JSON.
        }
        return body;
    }

    private static boolean timedOut(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof SocketTimeoutException) {
                return true;
            }
            String message = current.getMessage();
            if (message != null && message.toLowerCase().contains("timed out")) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static String encode(String caseId) {
        return UriUtils.encodePathSegment(caseId, StandardCharsets.UTF_8);
    }

    private static String trimTrailingSlash(String url) {
        if (url != null && url.endsWith("/")) {
            return url.substring(0, url.length() - 1);
        }
        return url;
    }
}
