package com.reconiq.reconciliation.audit;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;

/**
 * Generates a process-local signing key for tests. The key is written to a temp directory
 * and is not committed to the repository.
 */
public final class AuditSigningTestKeys {

    private static final Path PRIVATE_KEY;
    private static final Path PUBLIC_KEY;
    private static final Path OTHER_PRIVATE_KEY;

    static {
        try {
            Path directory = Files.createTempDirectory("reconiq-audit-signing-test-");
            directory.toFile().deleteOnExit();
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair keyPair = generator.generateKeyPair();
            KeyPair other = generator.generateKeyPair();
            PRIVATE_KEY = directory.resolve("audit-signing-private.pem");
            PUBLIC_KEY = directory.resolve("audit-signing-public.pem");
            OTHER_PRIVATE_KEY = directory.resolve("audit-signing-other.pem");
            Files.writeString(PRIVATE_KEY, pem("PRIVATE KEY", keyPair.getPrivate().getEncoded()));
            Files.writeString(PUBLIC_KEY, pem("PUBLIC KEY", keyPair.getPublic().getEncoded()));
            Files.writeString(OTHER_PRIVATE_KEY, pem("PRIVATE KEY", other.getPrivate().getEncoded()));
            PRIVATE_KEY.toFile().deleteOnExit();
            PUBLIC_KEY.toFile().deleteOnExit();
            OTHER_PRIVATE_KEY.toFile().deleteOnExit();
        } catch (Exception exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private AuditSigningTestKeys() {
    }

    public static Path privateKeyPath() {
        return PRIVATE_KEY;
    }

    public static Path publicKeyPath() {
        return PUBLIC_KEY;
    }

    public static Path otherPrivateKeyPath() {
        return OTHER_PRIVATE_KEY;
    }

    static String pem(String label, byte[] encoded) {
        return "-----BEGIN " + label + "-----\n"
                + Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(encoded)
                + "\n-----END " + label + "-----\n";
    }
}
