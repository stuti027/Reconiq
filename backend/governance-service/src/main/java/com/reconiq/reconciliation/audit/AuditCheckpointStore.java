package com.reconiq.reconciliation.audit;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.ByteBuffer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.reconiq.reconciliation.audit.AuditVerifyResponse.Problem;

/** Keeps the newest checkpoint in one file. The folder must not be on the database's storage or in its backups. */
@Component
public class AuditCheckpointStore {

    static final String FILE_NAME = "audit-checkpoint.json";

    private static final Logger log = LoggerFactory.getLogger(AuditCheckpointStore.class);

    private final AuditRecordSigner signer;
    private final Path file;
    private final ObjectMapper mapper = JsonMapper.builder().findAndAddModules().build();

    public AuditCheckpointStore(
            AuditRecordSigner signer, @Value("${audit.checkpoint.directory:}") String directory) {
        this.signer = signer;
        this.file = directory == null || directory.isBlank() ? null : Path.of(directory.trim(), FILE_NAME);
    }

    boolean isConfigured() {
        return file != null;
    }

    /** The stored checkpoint. Fails when there is none or it is not genuine: that is never treated as a new start. */
    synchronized AuditCheckpoint read() {
        if (!isConfigured()) {
            throw new AuditCheckpointException(Problem.CHECKPOINT_NOT_CONFIGURED,
                    "AUDIT_CHECKPOINT_DIR is not set, so a deleted or restored audit database cannot be detected.");
        }
        AuditCheckpoint checkpoint;
        try {
            checkpoint = mapper.readValue(Files.readAllBytes(file), AuditCheckpoint.class);
        } catch (NoSuchFileException missing) {
            throw new AuditCheckpointException(Problem.CHECKPOINT_MISSING, "There is no audit checkpoint at " + file
                    + ". On a new installation, create it once with --audit.checkpoint.initialize=true.", missing);
        } catch (JacksonException damaged) {
            throw new AuditCheckpointException(
                    Problem.CHECKPOINT_INVALID, "The audit checkpoint cannot be read as a checkpoint", damaged);
        } catch (IOException unreadable) {
            throw new AuditCheckpointException(
                    Problem.CHECKPOINT_UNAVAILABLE, "The audit checkpoint cannot be opened", unreadable);
        }
        if (checkpoint == null || !checkpoint.isSignatureValid(signer)) {
            throw new AuditCheckpointException(Problem.CHECKPOINT_INVALID, "The audit checkpoint was altered");
        }
        return checkpoint;
    }

    /** Moves the checkpoint forward to this head. It never moves back, also when requests finish out of order. */
    synchronized void advanceTo(AuditChainHead head) {
        if (read().sequence() < head.getLastSequence()) {
            write(head);
        }
    }

    /** Creates the first checkpoint. Refuses to replace an existing one. */
    synchronized void create(AuditChainHead head) {
        if (!isConfigured()) {
            read();
        }
        if (Files.exists(file)) {
            throw new AuditCheckpointException(Problem.CHECKPOINT_INVALID,
                    "There already is an audit checkpoint at " + file + ". It is not replaced.");
        }
        write(head);
    }

    private void write(AuditChainHead head) {
        AuditCheckpoint checkpoint = AuditCheckpoint.of(head, signer);
        Path next = file.resolveSibling(FILE_NAME + ".next");
        try {
            try (FileChannel channel = FileChannel.open(next, StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer bytes = ByteBuffer.wrap(mapper.writeValueAsBytes(checkpoint));
                while (bytes.hasRemaining()) {
                    channel.write(bytes);
                }
                channel.force(true);
            }
            // Replaced in one step, so a crash leaves the old checkpoint or the new one, never half of one.
            Files.move(next, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException exception) {
            throw new AuditCheckpointException(
                    Problem.CHECKPOINT_UNAVAILABLE, "The audit checkpoint could not be written", exception);
        }
        // A second trace outside the database, for installations that collect logs elsewhere.
        log.info("Audit checkpoint {} {}", checkpoint.sequence(), checkpoint.recordHash());
    }
}
