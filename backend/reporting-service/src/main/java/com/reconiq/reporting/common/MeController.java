package com.reconiq.reporting.common;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Part 7.10: who the dashboard is signed in as, and the one role this service enforces for them.
 *
 * The dashboard builds its user chip and menu from this answer instead of reading roles out of the token
 * itself, so the page and the API can never disagree about what a user may do. In Keycloak mode the
 * identity comes from the verified JWT; in dev mode from the X-Dev-User header.
 */
@RestController
public class MeController {

    /** The signed-in user. {@code authMode} is {@code dev} or {@code keycloak}. */
    public record Me(String username, Role role, String authMode) {
    }

    private final CurrentUser currentUser;
    private final String authMode;

    public MeController(CurrentUser currentUser, @Value("${reporting.auth-mode:dev}") String authMode) {
        this.currentUser = currentUser;
        this.authMode = authMode;
    }

    @GetMapping("/api/reporting/me")
    public Me me() {
        ReportingUser user = currentUser.get();
        return new Me(user.name(), user.role(), authMode);
    }
}
