package com.reconiq.reconciliation.security;

import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Who is calling, taken only from the authentication Spring Security has already verified.
 * The name follows reporting-service: preferred_username, then the token subject.
 */
public record AuthenticatedActor(String name, String roles) {

    private static final Set<String> KNOWN_ROLES = Set.of(TokenRoles.ADMIN, TokenRoles.REVIEWER, TokenRoles.VIEWER);

    public static AuthenticatedActor from(Authentication authentication) {
        String roles = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(authority -> authority != null && authority.startsWith("ROLE_"))
                .map(authority -> authority.substring("ROLE_".length()))
                .filter(KNOWN_ROLES::contains)
                .distinct()
                .sorted()
                .collect(Collectors.joining(","));
        return new AuthenticatedActor(nameOf(authentication), roles);
    }

    private static String nameOf(Authentication authentication) {
        String preferred = null;
        if (authentication instanceof JwtAuthenticationToken jwt) {
            preferred = jwt.getToken().getClaimAsString("preferred_username");
        } else if (authentication.getPrincipal() instanceof OidcUser user) {
            preferred = user.getPreferredUsername();
        }
        return preferred == null || preferred.isBlank() ? authentication.getName() : preferred;
    }
}
