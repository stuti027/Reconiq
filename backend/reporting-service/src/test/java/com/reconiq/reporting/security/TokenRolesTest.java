package com.reconiq.reporting.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

class TokenRolesTest {

    @Test
    void mapsRealmRolesToPrefixedAuthorities() {
        List<GrantedAuthority> authorities = TokenRoles.fromRoleNames(List.of("ADMIN", "REVIEWER", "VIEWER"));

        assertThat(authorities).extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_ADMIN", "ROLE_REVIEWER", "ROLE_VIEWER");
    }

    @Test
    void missingRolesProduceNoAuthorities() {
        assertThat(TokenRoles.fromRoleNames(null)).isEmpty();
        assertThat(TokenRoles.fromJwt(token(null))).isEmpty();
    }

    @Test
    void malformedRolesAreIgnored() {
        assertThat(TokenRoles.fromJwt(token(Map.of("role", "ADMIN")))).isEmpty();
        assertThat(TokenRoles.fromJwt(token(List.of("REVIEWER", 7, "", "ADMIN"))))
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_REVIEWER", "ROLE_ADMIN");
    }

    @Test
    void realmAccessRolesAreMappedWhenRolesClaimIsAbsent() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .subject("user-1")
                .issuedAt(Instant.parse("2026-09-06T10:00:00Z"))
                .expiresAt(Instant.parse("2026-09-06T11:00:00Z"))
                .claim("realm_access", Map.of("roles", List.of("VIEWER")))
                .build();

        assertThat(TokenRoles.fromJwt(jwt)).extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_VIEWER");
    }

    private static Jwt token(Object roles) {
        Jwt.Builder builder = Jwt.withTokenValue("token")
                .header("alg", "none")
                .subject("user-1")
                .issuedAt(Instant.parse("2026-09-06T10:00:00Z"))
                .expiresAt(Instant.parse("2026-09-06T11:00:00Z"));
        if (roles != null) {
            builder.claim("roles", roles);
        }
        return builder.build();
    }
}
