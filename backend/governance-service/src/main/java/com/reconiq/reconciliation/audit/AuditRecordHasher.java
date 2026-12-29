package com.reconiq.reconciliation.audit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;

public final class AuditRecordHasher {

    private AuditRecordHasher() {
    }

    /**
     * Records written before the hash chain keep their original format, so their stored hashes stay valid.
     * Chained records also cover the chain fields. Clearing those fields does not turn a chained record into an
     * older one, because its stored hash then no longer matches.
     */
    public static String createHash(AuditRecord record) {
        if (record.getSequenceNumber() == null
                && record.getPreviousHash() == null
                && record.getActorRoles() == null) {
            return createUnchainedHash(record);
        }
        StringBuilder payload = new StringBuilder("v2");
        for (Object field : new Object[] {
                record.getSequenceNumber(),
                record.getPreviousHash(),
                record.getOccurredAt(),
                record.getEventType(),
                record.getActor(),
                record.getActorRoles(),
                record.getAction(),
                record.getSource(),
                record.getDetails()}) {
            // The length prefix stops text from being moved between neighbouring fields unnoticed.
            String value = fieldValue(field);
            payload.append('|').append(field == null ? "null" : value.length()).append(':').append(value);
        }
        return sha256Hex(payload.toString());
    }

    /** One hash over all records written before the chain, in id order. The first chained record links to it. */
    static String hashOfUnchained(List<AuditRecord> records) {
        StringBuilder payload = new StringBuilder("audit-chain-start");
        for (AuditRecord record : records) {
            payload.append('|').append(record.getId()).append(':').append(record.getRecordHash());
        }
        return sha256Hex(payload.toString());
    }

    private static String createUnchainedHash(AuditRecord record) {
        String payload = fieldValue(record.getOccurredAt())
                + "|"
                + fieldValue(record.getEventType())
                + "|"
                + fieldValue(record.getActor())
                + "|"
                + fieldValue(record.getAction())
                + "|"
                + fieldValue(record.getSource())
                + "|"
                + fieldValue(record.getDetails());
        return sha256Hex(payload);
    }

    private static String fieldValue(Object field) {
        if (field == null) {
            return "";
        }
        return field.toString();
    }

    private static String sha256Hex(String payload) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashedBytes = digest.digest(payload.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < hashedBytes.length; i++) {
                String part = Integer.toHexString(0xff & hashedBytes[i]);
                if (part.length() == 1) {
                    hex.append('0');
                }
                hex.append(part);
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}
