package com.reconiq.reconciliation.audit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.stream.LongStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.reconiq.reconciliation.audit.AuditVerifyResponse.Problem;

/** Somebody who controls the database can empty it or restore an old copy. The checkpoint outside it must show that. */
@DataJpaTest
@Import({AuditService.class, AuditVerifyService.class, AuditRecordSigner.class, AuditCheckpointStore.class,
        AuditTestCheckpoint.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AuditCheckpointTest {

    private static final List<String> TABLES = List.of("audit_records", "audit_chain_head");

    private static Path folder;

    @DynamicPropertySource
    static void checkpoint(DynamicPropertyRegistry registry) {
        folder = AuditTestCheckpoint.useNewFolder(registry);
    }

    @Autowired
    private AuditTestCheckpoint checkpoint;

    @Autowired
    private AuditService auditService;

    @Autowired
    private AuditVerifyService verifyService;

    @Autowired
    private AuditRecordSigner signer;

    @Autowired
    private AuditRecordRepository records;

    @Autowired
    private AuditChainHeadRepository heads;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void start() {
        checkpoint.startNewTrail(folder);
    }

    @AfterEach
    void cleanUp() {
        records.deleteAll();
        heads.deleteAll();
        TABLES.forEach(table -> jdbc.execute("drop table if exists saved_" + table));
    }

    @Test
    void theCheckpointFollowsEveryEvent() {
        assertPasses(0);
        write(3);
        assertPasses(3);
    }

    @Test
    void deletingTheEntireHistoryIsDetectedAndCannotBeHiddenByNewEvents() {
        write(3);
        TABLES.forEach(table -> jdbc.update("delete from " + table));

        assertTrue(verifyService.verifyChain().passed(), "the database alone looks like a new, empty trail");
        assertRefusedWith(Problem.HISTORY_ROLLED_BACK);
        assertEquals(0, records.count());
    }

    @Test
    void restoringAnOlderSnapshotIsDetectedAndCannotBeHiddenByNewEvents() {
        write(2);
        takeSnapshot();
        write(2);
        restoreSnapshot();

        assertTrue(verifyService.verifyChain().passed(), "the database alone looks like a shorter, genuine trail");
        assertRefusedWith(Problem.HISTORY_ROLLED_BACK);
        assertEquals(2, records.count());
    }

    @Test
    void aDifferentGenuineHistoryOfTheSameOrGreaterLengthIsDetected() throws IOException {
        write(1);
        takeSnapshot();
        byte[] atOne = Files.readAllBytes(file());
        write(3);
        byte[] atFour = Files.readAllBytes(file());

        // Every record and the head carry real signatures here, but the trail is not the one the checkpoint saw.
        restoreSnapshot();
        Files.write(file(), atOne);
        write(4);
        Files.write(file(), atFour);

        assertTrue(verifyService.verifyChain().passed());
        assertRefusedWith(Problem.HISTORY_ROLLED_BACK);
    }

    @Test
    void editedDeletedAndReorderedRecordsAreStillFound() {
        write(3);
        jdbc.update("update audit_records set action = 'REJECT' where sequence_number = 2");
        assertProblem(Problem.RECORD_ALTERED);

        checkpoint.startNewTrail(folder);
        write(3);
        jdbc.update("delete from audit_records where sequence_number = 2");
        assertProblem(Problem.RECORDS_MISSING);

        checkpoint.startNewTrail(folder);
        write(3);
        jdbc.update("delete from audit_records where sequence_number = 3");
        assertProblem(Problem.RECORDS_MISSING);

        checkpoint.startNewTrail(folder);
        List<Long> ids = LongStream.range(0, 2).mapToObj(i -> write(1)).toList();
        jdbc.update("update audit_records set id = -1 where id = ?", ids.get(0));
        jdbc.update("update audit_records set id = ? where id = ?", ids.get(0), ids.get(1));
        jdbc.update("update audit_records set id = ? where id = -1", ids.get(1));
        assertProblem(Problem.ORDER_CHANGED);
    }

    @Test
    void aDeletedCheckpointIsNotReplacedAlsoWhenTheDatabaseIsEmptiedToo() throws IOException {
        write(2);
        Files.delete(file());
        assertRefusedWith(Problem.CHECKPOINT_MISSING);

        TABLES.forEach(table -> jdbc.update("delete from " + table));
        assertRefusedWith(Problem.CHECKPOINT_MISSING);
        assertFalse(Files.exists(file()));
    }

    @Test
    void aChangedCheckpointIsDetected() throws IOException {
        write(2);
        String genuine = Files.readString(file());
        AuditCheckpoint otherKey = AuditCheckpoint.of(heads.findAll().get(0), new AuditRecordSigner());
        for (String changed : List.of(
                genuine.replace("\"sequence\":2", "\"sequence\":1"),
                genuine.replaceFirst("\"recordHash\":\"[0-9a-f]{4}", "\"recordHash\":\"0000"),
                genuine.replaceFirst("\"signature\":\"[^\"]+", "\"signature\":\"" + otherKey.signature()),
                genuine.replaceFirst("\"signature\":\"[^\"]+", "\"signature\":\""),
                genuine.substring(0, genuine.length() / 2), "", "null", "{}", "[]")) {
            Files.writeString(file(), changed);
            assertRefusedWith(Problem.CHECKPOINT_INVALID);
        }

        Files.writeString(file(), genuine);
        assertPasses(2);
    }

    @Test
    void aCheckpointLeftBehindByACrashIsAcceptedAndCatchesUp() throws IOException {
        write(1);
        byte[] old = Files.readAllBytes(file());
        write(2);
        Files.write(file(), old);

        assertPasses(1);
        write(1);
        assertPasses(4);
    }

    @Test
    void whenTheCheckpointCannotBeWrittenLaterEventsAreRefused() throws IOException {
        Path blocker = Files.createDirectory(folder.resolve(AuditCheckpointStore.FILE_NAME + ".next"));
        try {
            write(1);
            assertThrows(AuditCheckpointException.class, () -> write(1));
            assertEquals(1, records.count());
        } finally {
            Files.delete(blocker);
        }

        write(1);
        assertPasses(2);
    }

    @Test
    void theFirstCheckpointCoversOlderRecordsAndIsRecorded() throws IOException {
        records.deleteAll();
        heads.deleteAll();
        Files.delete(file());
        AuditRecord older = writeUnchained();
        assertProblem(Problem.CHECKPOINT_MISSING);

        assertEquals("CHECKPOINT_CREATED", auditService.initializeCheckpoint().getAction());

        assertPasses(1);
        assertEquals(2, records.count());
        jdbc.update("delete from audit_records where id = ?", older.getId());
        assertProblem(Problem.RECORDS_MISSING);
    }

    @Test
    void theFirstCheckpointIsRefusedWhenThereIsOneOrTheTrailIsDamaged() throws IOException {
        write(2);
        byte[] existing = Files.readAllBytes(file());
        assertThrows(IllegalStateException.class, () -> auditService.initializeCheckpoint());
        assertArrayEquals(existing, Files.readAllBytes(file()));

        Files.delete(file());
        jdbc.update("update audit_records set actor = 'mallory' where sequence_number = 1");
        assertThrows(IllegalStateException.class, () -> auditService.initializeCheckpoint());
        assertFalse(Files.exists(file()));
        assertEquals(2, records.count());
    }

    private static Path file() {
        return folder.resolve(AuditCheckpointStore.FILE_NAME);
    }

    private void assertPasses(long checkpointSequence) {
        AuditVerifyResponse result = verifyService.verifyAll();
        assertNull(result.problem());
        assertTrue(result.passed());
        assertEquals(checkpointSequence, result.checkpointSequence());
    }

    private void assertProblem(Problem problem) {
        AuditVerifyResponse result = verifyService.verifyAll();
        assertEquals(problem, result.problem());
        assertFalse(result.passed());
    }

    /** Verification fails, no event is accepted, and verification still fails afterwards. */
    private void assertRefusedWith(Problem problem) {
        assertProblem(problem);
        assertThrows(AuditCheckpointException.class, () -> write(1));
        assertProblem(problem);
    }

    /** Returns the id of the last record written. */
    private long write(int count) {
        long id = 0;
        for (int i = 0; i < count; i++) {
            id = auditService.recordSystemEvent("asha", "REVIEWER", "APPROVE", "test", "caseId=" + i).getId();
        }
        return id;
    }

    private void takeSnapshot() {
        TABLES.forEach(table -> jdbc.execute("create table saved_" + table + " as select * from " + table));
    }

    private void restoreSnapshot() {
        TABLES.forEach(table -> {
            jdbc.update("delete from " + table);
            jdbc.update("insert into " + table + " select * from saved_" + table);
        });
    }

    private AuditRecord writeUnchained() {
        AuditRecord record = new AuditRecord();
        record.setOccurredAt(Instant.parse("2026-09-06T10:00:00.123456Z"));
        record.setEventType("USER");
        record.setActor("asha");
        record.setAction("LOGIN");
        record.setRecordHash(AuditRecordHasher.createHash(record));
        record.setRecordSignature(signer.signHash(record.getRecordHash()));
        return records.saveAndFlush(record);
    }
}
