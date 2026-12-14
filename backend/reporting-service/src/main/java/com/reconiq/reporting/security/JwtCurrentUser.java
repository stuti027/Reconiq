package com.reconiq.reporting.security;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import com.reconiq.reporting.common.CurrentUser;
import com.reconiq.reporting.common.ForbiddenException;
import com.reconiq.reporting.common.ReportingUser;
import com.reconiq.reporting.common.Role;

/**
 * Keycloak mode: identity and roles come from the verified JWT, never from request headers.
 */
@Component
@ConditionalOnProperty(name = "reporting.auth-mode", havingValue = "keycloak")
public class JwtCurrentUser implements CurrentUser {

    @Override
    public ReportingUser get() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken jwtAuthentication) || !authentication.isAuthenticated()) {
            throw new ForbiddenException("Authentication required");
        }
        Jwt jwt = jwtAuthentication.getToken();
        return new ReportingUser(username(jwt), role(jwtAuthentication));
    }

    static String username(Jwt jwt) {
        String preferred = jwt.getClaimAsString("preferred_username");
        if (preferred != null && !preferred.isBlank()) {
            return preferred;
        }
        String subject = jwt.getSubject();
        return subject == null ? "" : subject;
    }

    private static Role role(Authentication authentication) {
        boolean reviewer = false;
        boolean viewer = false;
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            String name = authority.getAuthority();
            if ("ROLE_ADMIN".equals(name)) {
                return Role.ADMIN;
            }
            if ("ROLE_REVIEWER".equals(name)) {
                reviewer = true;
            }
            if ("ROLE_VIEWER".equals(name)) {
                viewer = true;
            }
        }
        if (reviewer) {
            return Role.REVIEWER;
        }
        if (viewer) {
            return Role.VIEWER;
        }
        return Role.VIEWER;
    }
}
