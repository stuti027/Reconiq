package com.reconiq.reporting.security;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Turns role names from an OIDC/JWT token into Spring authorities.
 * Spring's hasRole("ADMIN") looks for the authority ROLE_ADMIN.
 * Mapping matches Phase 8 TokenRoles: each role name becomes ROLE_ plus that name.
 */
public final class TokenRoles {

    public static final String ADMIN = "ADMIN";
    public static final String REVIEWER = "REVIEWER";
    public static final String VIEWER = "VIEWER";

    private TokenRoles() {
    }

    public static List<GrantedAuthority> fromRoleNames(List<String> roleNames) {
        List<GrantedAuthority> authorities = new ArrayList<>();
        if (roleNames == null) {
            return authorities;
        }
        for (String roleName : roleNames) {
            if (roleName == null || roleName.isEmpty()) {
                continue;
            }
            authorities.add(new SimpleGrantedAuthority("ROLE_" + roleName));
        }
        return authorities;
    }

    public static List<GrantedAuthority> fromJwt(Jwt jwt) {
        if (jwt == null) {
            return List.of();
        }
        return fromRoleNames(roleNames(jwt));
    }

    static List<String> roleNames(Jwt jwt) {
        Object roles = jwt.getClaim("roles");
        if (roles != null) {
            return strings(roles);
        }
        Object realmAccess = jwt.getClaim("realm_access");
        if (realmAccess instanceof Map<?, ?> map) {
            return strings(map.get("roles"));
        }
        return List.of();
    }

    private static List<String> strings(Object claim) {
        if (claim instanceof String text) {
            if (text.isBlank()) {
                return List.of();
            }
            return List.of(text);
        }
        if (!(claim instanceof Collection<?> values)) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        for (Object value : values) {
            if (value instanceof String text && !text.isBlank()) {
                names.add(text);
            }
        }
        return names;
    }
}
