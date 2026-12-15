package com.reconiq.reporting.review;

import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Optional Phase 8 system-event write.
 * A failed audit write is logged and does not undo a successful review action.
 */
@Component
public class AuditClient {

    private static final Logger log = LoggerFactory.getLogger(AuditClient.class);

    private final RestClient restClient;
    private final boolean enabled;
    private final String phase8Url;

    public AuditClient(
            RestClient reportingRestClient,
            @Value("${reporting.audit.enabled:false}") boolean enabled,
            @Value("${reporting.services.phase8-url:http://127.0.0.1:8092}") String phase8Url) {
        this.restClient = reportingRestClient;
        this.enabled = enabled;
        this.phase8Url = trimTrailingSlash(phase8Url);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void recordSuccessfulReview(String action, String caseId, String reviewer) {
        if (!enabled) {
            return;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("actor", reviewer);
        body.put("action", action);
        body.put("source", "reporting-service");
        body.put("details", "caseId=" + caseId + "; reviewer=" + reviewer);
        try {
            RestClient.RequestBodySpec request = restClient.post()
                    .uri(phase8Url + "/api/audit/system-events")
                    .contentType(MediaType.APPLICATION_JSON);
            String bearer = verifiedBearerToken();
            if (bearer != null) {
                request = request.header("Authorization", "Bearer " + bearer);
            }
            request.body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RuntimeException e) {
            log.warn("Phase 8 audit write failed after a successful review action");
        }
    }

    /**
     * Forwards only the JWT already verified by Spring Security.
     * Request bodies and caller-supplied headers are not used as the token source.
     */
    static String verifiedBearerToken() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken jwtAuthentication) || !authentication.isAuthenticated()) {
            return null;
        }
        String token = jwtAuthentication.getToken().getTokenValue();
        if (token == null || token.isBlank()) {
            return null;
        }
        return token;
    }

    private static String trimTrailingSlash(String url) {
        if (url != null && url.endsWith("/")) {
            return url.substring(0, url.length() - 1);
        }
        return url;
    }
}
