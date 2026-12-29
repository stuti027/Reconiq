package com.reconiq.reporting.security;

import java.io.IOException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoders;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

import jakarta.servlet.http.HttpServletResponse;

/**
 * Dev mode keeps the existing open API and X-Dev-User identity.
 * Keycloak mode validates bearer JWTs and enforces role rules.
 */
@Configuration
@EnableWebSecurity
public class ReportingSecurityConfiguration {

    @Bean
    @ConditionalOnProperty(name = "reporting.auth-mode", havingValue = "dev", matchIfMissing = true)
    SecurityFilterChain devSecurityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll());
        return http.build();
    }

    @Bean
    @ConditionalOnProperty(name = "reporting.auth-mode", havingValue = "keycloak")
    SecurityFilterChain keycloakSecurityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                // CORS inside the security filters (part 7.9 finding). Without it, a 401 or 403 written by these filters
                // carried no Access-Control-Allow-Origin header, so the browser hid it as "Failed to fetch" and the
                // dashboard could not tell "sign in again" from "access denied". With no CorsConfigurationSource bean,
                // Spring Security reuses the MVC CORS rules from CorsConfig, so there is still one list of origins.
                .cors(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/reporting/review/**").hasRole(TokenRoles.REVIEWER)
                        .requestMatchers("/api/reporting/runtime-counters", "/api/reporting/runtime-counters/**")
                        .hasRole(TokenRoles.ADMIN)
                        .requestMatchers("/api/reporting/**").authenticated()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
                        .authenticationEntryPoint((request, response, exception) ->
                                writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "Authentication required"))
                        .accessDeniedHandler((request, response, exception) ->
                                writeError(response, HttpServletResponse.SC_FORBIDDEN, "Role not allowed")))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, exception) ->
                                writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "Authentication required"))
                        .accessDeniedHandler((request, response, exception) ->
                                writeError(response, HttpServletResponse.SC_FORBIDDEN, "Role not allowed")));
        return http.build();
    }

    @Bean
    @ConditionalOnProperty(name = "reporting.auth-mode", havingValue = "keycloak")
    JwtDecoder jwtDecoder(
            @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri:}") String issuerUri,
            @Value("${reporting.oidc.jwk-set-uri:}") String jwkSetUri) {
        if (issuerUri == null || issuerUri.isBlank()) {
            throw new IllegalStateException("OIDC_ISSUER_URI must be set when AUTH_MODE=keycloak");
        }
        if (jwkSetUri == null || jwkSetUri.isBlank()) {
            return JwtDecoders.fromIssuerLocation(issuerUri);
        }
        return issuerCheckedDecoder(issuerUri, jwkSetUri);
    }

    /**
     * For Docker (part 7.10). Tokens carry the issuer the browser used (http://localhost:8180/realms/reconiq), but
     * inside a container "localhost" is the container itself. So the signing keys are fetched from the Keycloak
     * address on the Docker network (OIDC_JWK_SET_URI), while the issuer claim is still checked against
     * OIDC_ISSUER_URI. Signature, expiry and issuer are all verified, as with the issuer-only setup.
     */
    static JwtDecoder issuerCheckedDecoder(String issuerUri, String jwkSetUri) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(issuerUri));
        return decoder;
    }

    private static JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(TokenRoles::fromJwt);
        return converter;
    }

    private static void writeError(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"error\":\"" + message + "\"}");
    }
}
