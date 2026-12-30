package com.reconiq.reconciliation.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoderFactory;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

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
 * The Docker set-up: signing keys come from an internal address, but tokens must still name the public issuer.
 * Uses the real decoders and a real key server, and the issuer address itself is not reachable.
 */
@SpringBootTest
@AutoConfigureMockMvc
class IssuerValidationTest {

    private static final String ISSUER = "http://localhost:9/realms/reconiq";
    private static final RSAKey KEY = newKey();
    private static final HttpServer KEY_SERVER = startKeyServer();
    private static final String INTERNAL =
            "http://127.0.0.1:" + KEY_SERVER.getAddress().getPort() + "/realms/reconiq";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtDecoderFactory<ClientRegistration> idTokenDecoderFactory;

    @Autowired
    private ClientRegistrationRepository clientRegistrations;

    @DynamicPropertySource
    static void dockerAddresses(DynamicPropertyRegistry registry) {
        registry.add("OIDC_ISSUER_URI", () -> ISSUER);
        registry.add("OIDC_INTERNAL_URI", () -> INTERNAL);
    }

    @AfterAll
    static void stopKeyServer() {
        KEY_SERVER.stop(0);
    }

    @Test
    void apiAcceptsOnlyTokensFromTheConfiguredIssuer() throws Exception {
        assertEquals(200, verifyAudit(token(ISSUER, KEY, 300)));

        assertEquals(401, verifyAudit(token(INTERNAL, KEY, 300)));
        assertEquals(401, verifyAudit(token("http://localhost:9/realms/other", KEY, 300)));
        assertEquals(401, verifyAudit(token(null, KEY, 300)));
    }

    @Test
    void apiRefusesExpiredTokensAndUnknownKeys() throws Exception {
        assertEquals(401, verifyAudit(token(ISSUER, KEY, -300)));
        assertEquals(401, verifyAudit(token(ISSUER, newKey(), 300)));
    }

    @Test
    void browserLoginAcceptsOnlyIdTokensFromTheConfiguredIssuer() throws Exception {
        JwtDecoder decoder = idTokenDecoderFactory.createDecoder(
                clientRegistrations.findByRegistrationId("reconiq"));

        assertEquals("user-1", decoder.decode(token(ISSUER, KEY, 300)).getSubject());

        for (String wrong : new String[] {INTERNAL, "http://localhost:9/realms/other", null}) {
            String token = token(wrong, KEY, 300);
            JwtValidationException refused =
                    assertThrows(JwtValidationException.class, () -> decoder.decode(token));
            assertTrue(refused.getMessage().contains("iss"), refused.getMessage());
        }
    }

    private int verifyAudit(String token) throws Exception {
        return mockMvc.perform(post("/api/admin/audit/verify").header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getStatus();
    }

    private static String token(String issuer, RSAKey key, int secondsLeft) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(issuer)
                .subject("user-1")
                .audience("test-client")
                .claim("roles", List.of("ADMIN"))
                .issueTime(Date.from(now.minusSeconds(600)))
                .expirationTime(Date.from(now.plusSeconds(secondsLeft)))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    private static RSAKey newKey() {
        try {
            return new RSAKeyGenerator(2048).keyIDFromThumbprint(true).generate();
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static HttpServer startKeyServer() {
        try {
            byte[] keys = new JWKSet(KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/realms/reconiq/protocol/openid-connect/certs", exchange -> {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, keys.length);
                exchange.getResponseBody().write(keys);
                exchange.close();
            });
            server.start();
            return server;
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
