package com.reconiq.reconciliation.audit;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * Loads the persistent RSA key used to sign audit records.
 * Key material comes from configuration or a file path and is never generated at startup.
 */
public final class AuditSigningKeyLoader {

    private static final int MINIMUM_RSA_BITS = 2048;
    private static final byte[] MATCH_PROBE = "reconiq-audit-signing-key".getBytes(StandardCharsets.UTF_8);

    private AuditSigningKeyLoader() {
    }

    public static KeyPair load(
            String privateKey,
            String publicKey,
            String privateKeyPath,
            String publicKeyPath) {
        String privateMaterial = material(privateKey, privateKeyPath, "private");
        if (privateMaterial == null) {
            throw new IllegalStateException(
                    "Audit signing key is not configured. Set AUDIT_SIGNING_PRIVATE_KEY_PATH "
                            + "or AUDIT_SIGNING_PRIVATE_KEY to a persistent RSA private key. "
                            + "A new signing key is not generated at startup.");
        }

        PrivateKey loadedPrivate = parsePrivateKey(privateMaterial);
        String publicMaterial = material(publicKey, publicKeyPath, "public");
        PublicKey loadedPublic = publicMaterial == null
                ? derivePublicKey(loadedPrivate)
                : parsePublicKey(publicMaterial);

        requireRsaKey(loadedPublic);
        requireMatchingKeys(loadedPrivate, loadedPublic);
        return new KeyPair(loadedPublic, loadedPrivate);
    }

    private static String material(String inline, String path, String kind) {
        if (hasText(path)) {
            return readKeyFile(path.trim(), kind);
        }
        if (hasText(inline)) {
            return inline;
        }
        return null;
    }

    private static String readKeyFile(String path, String kind) {
        Path file = Path.of(path);
        if (!Files.isRegularFile(file)) {
            throw new IllegalStateException("Audit signing " + kind + " key file was not found: " + path);
        }
        try {
            String contents = Files.readString(file, StandardCharsets.UTF_8);
            if (!hasText(contents)) {
                throw new IllegalStateException("Audit signing " + kind + " key file is empty: " + path);
            }
            return contents;
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Audit signing " + kind + " key file could not be read: " + path,
                    exception);
        }
    }

    private static PrivateKey parsePrivateKey(String material) {
        String normalized = material.replace("\\n", "\n").trim();
        if (normalized.contains("BEGIN ENCRYPTED PRIVATE KEY")
                || normalized.contains("BEGIN RSA PRIVATE KEY") && normalized.contains("Proc-Type: 4,ENCRYPTED")) {
            throw new IllegalStateException(
                    "Encrypted audit signing private keys are not supported. "
                            + "Provide an unencrypted PKCS#8 private key.");
        }
        try {
            byte[] decoded = decodePem(normalized);
            if (normalized.contains("BEGIN RSA PRIVATE KEY")) {
                decoded = pkcs1ToPkcs8(decoded);
            }
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(decoded));
        } catch (IllegalArgumentException | GeneralSecurityException exception) {
            throw new IllegalStateException("Audit signing private key is invalid", exception);
        }
    }

    private static PublicKey parsePublicKey(String material) {
        String normalized = material.replace("\\n", "\n").trim();
        try {
            byte[] decoded = decodePem(normalized);
            return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(decoded));
        } catch (IllegalArgumentException | GeneralSecurityException exception) {
            throw new IllegalStateException("Audit signing public key is invalid", exception);
        }
    }

    private static PublicKey derivePublicKey(PrivateKey privateKey) {
        if (!(privateKey instanceof RSAPrivateCrtKey crtKey)) {
            throw new IllegalStateException(
                    "Audit signing public key is required because the private key does not include CRT parameters. "
                            + "Set AUDIT_SIGNING_PUBLIC_KEY_PATH or AUDIT_SIGNING_PUBLIC_KEY.");
        }
        try {
            return KeyFactory.getInstance("RSA").generatePublic(
                    new RSAPublicKeySpec(crtKey.getModulus(), crtKey.getPublicExponent()));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Could not derive the audit signing public key", exception);
        }
    }

    private static void requireRsaKey(PublicKey publicKey) {
        if (!(publicKey instanceof RSAPublicKey rsaPublicKey)) {
            throw new IllegalStateException("Audit signing key must be an RSA key");
        }
        if (rsaPublicKey.getModulus().bitLength() < MINIMUM_RSA_BITS) {
            throw new IllegalStateException("Audit signing RSA key must be at least 2048 bits");
        }
    }

    private static void requireMatchingKeys(PrivateKey privateKey, PublicKey publicKey) {
        try {
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(privateKey);
            signature.update(MATCH_PROBE);
            byte[] signed = signature.sign();
            signature.initVerify(publicKey);
            signature.update(MATCH_PROBE);
            if (!signature.verify(signed)) {
                throw new IllegalStateException("Audit signing public key does not match the private key");
            }
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Audit signing public key does not match the private key", exception);
        }
    }

    private static byte[] decodePem(String material) {
        String body = material
                .replaceAll("-----BEGIN [A-Z0-9 ]+-----", "")
                .replaceAll("-----END [A-Z0-9 ]+-----", "")
                .replaceAll("\\s", "");
        if (body.isEmpty()) {
            throw new IllegalArgumentException("empty key");
        }
        return Base64.getDecoder().decode(body);
    }

    private static byte[] pkcs1ToPkcs8(byte[] pkcs1) {
        byte[] version = {0x02, 0x01, 0x00};
        byte[] algorithmIdentifier = {
                0x30, 0x0d,
                0x06, 0x09, 0x2a, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xf7, 0x0d, 0x01, 0x01, 0x01,
                0x05, 0x00
        };
        byte[] privateKeyOctets = derValue(0x04, pkcs1);
        byte[] body = concat(version, algorithmIdentifier, privateKeyOctets);
        return derValue(0x30, body);
    }

    private static byte[] derValue(int tag, byte[] content) {
        byte[] length = derLength(content.length);
        byte[] encoded = new byte[1 + length.length + content.length];
        encoded[0] = (byte) tag;
        System.arraycopy(length, 0, encoded, 1, length.length);
        System.arraycopy(content, 0, encoded, 1 + length.length, content.length);
        return encoded;
    }

    private static byte[] derLength(int length) {
        if (length < 128) {
            return new byte[] {(byte) length};
        }
        if (length < 256) {
            return new byte[] {(byte) 0x81, (byte) length};
        }
        return new byte[] {(byte) 0x82, (byte) (length >> 8), (byte) length};
    }

    private static byte[] concat(byte[] first, byte[] second, byte[] third) {
        byte[] combined = new byte[first.length + second.length + third.length];
        System.arraycopy(first, 0, combined, 0, first.length);
        System.arraycopy(second, 0, combined, first.length, second.length);
        System.arraycopy(third, 0, combined, first.length + second.length, third.length);
        return combined;
    }

    private static boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }
}
