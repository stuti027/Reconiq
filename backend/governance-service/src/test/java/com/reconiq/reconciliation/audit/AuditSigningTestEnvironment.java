package com.reconiq.reconciliation.audit;

import java.util.HashMap;
import java.util.Map;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Supplies a generated persistent test key when signing configuration is absent.
 * Production startup still requires an explicitly configured key.
 */
public class AuditSigningTestEnvironment implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (hasText(environment.getProperty("audit.signing.private-key-path"))
                || hasText(environment.getProperty("audit.signing.private-key"))
                || hasText(environment.getProperty("AUDIT_SIGNING_PRIVATE_KEY_PATH"))
                || hasText(environment.getProperty("AUDIT_SIGNING_PRIVATE_KEY"))) {
            return;
        }
        Map<String, Object> values = new HashMap<>();
        values.put("audit.signing.private-key-path", AuditSigningTestKeys.privateKeyPath().toString());
        values.put("audit.signing.public-key-path", AuditSigningTestKeys.publicKeyPath().toString());
        environment.getPropertySources().addFirst(new MapPropertySource("auditSigningTestKeys", values));
    }

    private static boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }
}
