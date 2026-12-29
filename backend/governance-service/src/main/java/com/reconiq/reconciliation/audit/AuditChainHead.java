package com.reconiq.reconciliation.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * The newest link of the audit hash chain, in a single signed row.
 * Without it, deleting the most recent records would leave a shorter chain that still looks complete.
 */
@Entity
@Table(name = "audit_chain_head")
public class AuditChainHead {

    static final int ID = 1;

    @Id
    private Integer id = ID;

    @Column(nullable = false)
    private long lastSequence;

    @Column(nullable = false, length = 64)
    private String lastHash;

    @Column(nullable = false, length = 512)
    private String signature;

    protected AuditChainHead() {
    }

    AuditChainHead(long lastSequence, String lastHash, AuditRecordSigner signer) {
        moveTo(lastSequence, lastHash, signer);
    }

    void moveTo(long sequence, String hash, AuditRecordSigner signer) {
        this.lastSequence = sequence;
        this.lastHash = hash;
        this.signature = signer.signHash(signedText());
    }

    boolean isSignatureValid(AuditRecordSigner signer) {
        return signer.verify(signedText(), signature);
    }

    /** The prefix keeps a head signature from ever being valid as a record signature. */
    private String signedText() {
        return "audit-chain-head|" + lastSequence + "|" + lastHash;
    }

    public long getLastSequence() {
        return lastSequence;
    }

    public String getLastHash() {
        return lastHash;
    }
}
