package com.reconiq.reconciliation.audit;

import java.time.Instant;

/**
 * The newest link of the audit chain, signed and kept outside the database.
 * The chain head in the database is lost or restored together with the records. This copy is not, so it still says how
 * far the trail had reached.
 */
public record AuditCheckpoint(long sequence, String recordHash, Instant writtenAt, String signature) {

    static AuditCheckpoint of(AuditChainHead head, AuditRecordSigner signer) {
        Instant now = Instant.now();
        return new AuditCheckpoint(head.getLastSequence(), head.getLastHash(), now,
                signer.signHash(signedText(head.getLastSequence(), head.getLastHash(), now)));
    }

    boolean isSignatureValid(AuditRecordSigner signer) {
        return signer.verify(signedText(sequence, recordHash, writtenAt), signature);
    }

    /** The prefix keeps a record or chain head signature from ever being valid here. */
    private static String signedText(long sequence, String recordHash, Instant writtenAt) {
        return "audit-checkpoint|v1|" + sequence + "|" + recordHash + "|" + writtenAt;
    }
}
