package com.reconiq.reconciliation.audit;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.springframework.boot.test.context.TestComponent;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.DynamicPropertyRegistry;

/** Gives a test class its own checkpoint folder, and starts the trail and the checkpoint again between tests. */
@TestComponent
class AuditTestCheckpoint {

    private final AuditRecordRepository records;
    private final AuditChainHeadRepository heads;
    private final AuditRecordSigner signer;
    private final AuditCheckpointStore store;

    AuditTestCheckpoint(AuditRecordRepository records, AuditChainHeadRepository heads, AuditRecordSigner signer,
            AuditCheckpointStore store) {
        this.records = records;
        this.heads = heads;
        this.signer = signer;
        this.store = store;
    }

    static Path useNewFolder(DynamicPropertyRegistry registry) {
        try {
            Path folder = Files.createTempDirectory("reconiq-audit-checkpoint-test-");
            registry.add("audit.checkpoint.directory", folder::toString);
            return folder;
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** Empties the trail, as a new installation. */
    void startNewTrail(Path folder) {
        records.deleteAll();
        startFromStoredRecords(folder);
    }

    /** Takes the records stored now as the ones from before the chain. */
    void startFromStoredRecords(Path folder) {
        try {
            Files.deleteIfExists(folder.resolve(AuditCheckpointStore.FILE_NAME));
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
        heads.deleteAll();
        String start = AuditRecordHasher.hashOfUnchained(records.findAll(Sort.by("id")));
        store.create(heads.saveAndFlush(new AuditChainHead(0, start, signer)));
    }
}
