package com.reconiq.reporting.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidationException;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;

/**
 * The Docker setup (part 7.10): keys come from an internal address, the issuer claim is still checked.
 * A local HTTP server plays Keycloak's key endpoint; tokens are really signed, so the signature check is real too.
 */
class IssuerCheckedDecoderTest {

    private static final String ISSUER = "http://localhost:8180/realms/reconiq";

    private HttpServer keyServer;
    private RSAKey signingKey;
    private String jwkSetUri;

    @BeforeEach
    void startKeyServer() throws Exception {
        signingKey = new RSAKeyGenerator(2048).keyID("test-key").generate();
        byte[] jwks = new JWKSet(signingKey.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
        keyServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        keyServer.createContext("/certs", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, jwks.length);
            exchange.getResponseBody().write(jwks);
            exchange.close();
        });
        keyServer.start();
        jwkSetUri = "http://127.0.0.1:" + keyServer.getAddress().getPort() + "/certs";
    }

    @AfterEach
    void stopKeyServer() {
        keyServer.stop(0);
    }

    @Test
    void tokenFromTheConfiguredIssuerIsAccepted() throws Exception {
        JwtDecoder decoder = ReportingSecurityConfiguration.issuerCheckedDecoder(ISSUER, jwkSetUri);

        Jwt jwt = decoder.decode(token(ISSUER, signingKey));

        assertThat(jwt.getClaimAsString("preferred_username")).isEqualTo("reviewer");
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("REVIEWER");
    }

    @Test
    void tokenFromAnotherIssuerIsRejected() throws Exception {
        JwtDecoder decoder = ReportingSecurityConfiguration.issuerCheckedDecoder(ISSUER, jwkSetUri);

        assertThatThrownBy(() -> decoder.decode(token("http://evil.example/realms/reconiq", signingKey)))
                .isInstanceOf(JwtValidationException.class)
                .hasMessageContaining("iss");
    }

    @Test
    void tokenSignedWithAnotherKeyIsRejected() throws Exception {
        JwtDecoder decoder = ReportingSecurityConfiguration.issuerCheckedDecoder(ISSUER, jwkSetUri);
        RSAKey otherKey = new RSAKeyGenerator(2048).keyID("test-key").generate();

        assertThatThrownBy(() -> decoder.decode(token(ISSUER, otherKey)))
                .hasMessageContaining("signature");
    }

    private static String token(String issuer, RSAKey key) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(issuer)
                .subject("reviewer-id")
                .claim("preferred_username", "reviewer")
                .claim("roles", List.of("REVIEWER"))
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(300)))
                .jwtID(UUID.randomUUID().toString())
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }
}
