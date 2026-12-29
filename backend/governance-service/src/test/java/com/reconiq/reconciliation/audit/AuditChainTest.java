package com.reconiq.reconciliation.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.reconiq.reconciliation.audit.AuditVerifyResponse.Problem;

/**
 * Deleted, reordered, and altered audit records must all be found from the database alone.
 * AuditCheckpointTest covers what only the checkpoint outside the database can show.
 */
@DataJpaTest
@Import({AuditService.class, AuditVerifyService.class, AuditRecordSigner.class,
        AuditCheckpointStore.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AuditChainTest {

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

    /** Also afterwards: other test classes can share this database. */
    @BeforeEach
    @AfterEach
    void clear() {
        records.deleteAll();
        heads.deleteAll();
    }

    @Test
    void recordsAreLinkedAndTheUntouchedChainPasses() {
        List<AuditRecord> chain = write(3);

        assertEquals(List.of(1L, 2L, 3L), chain.stream().map(AuditRecord::getSequenceNumber).toList());
        assertEquals(chain.get(0).getRecordHash(), chain.get(1).getPreviousHash());
        assertEquals(chain.get(1).getRecordHash(), chain.get(2).getPreviousHash());
        AuditVerifyResponse result = verifyService.verifyChain();
        assertTrue(result.passed());
        assertNull(result.problem());
        assertEquals(3L, result.chainLength());
        assertEquals(chain.get(2).getRecordHash(), result.chainHead());
    }

    @Test
    void deletedFirstMiddleOrSeveralRecordsAreDetected() {
        for (List<Integer> deleted : List.of(List.of(0), List.of(1), List.of(1, 2))) {
            clear();
            List<AuditRecord> chain = write(4);
            deleted.forEach(index -> delete(chain.get(index)));

            AuditRecord next = chain.get(deleted.get(deleted.size() - 1) + 1);
            assertProblem(Problem.RECORDS_MISSING, next.getId());
        }
    }

    @Test
    void deletedNewestRecordsAreDetectedAlsoAfterMoreAreWritten() {
        List<AuditRecord> chain = write(3);
        delete(chain.get(1));
        delete(chain.get(2));
        assertProblem(Problem.RECORDS_MISSING, null);

        AuditRecord later = write(1).get(0);
        assertProblem(Problem.RECORDS_MISSING, later.getId());
    }

    @Test
    void deletingEveryRecordIsDetected() {
        write(2);
        jdbc.update("delete from audit_records");

        assertProblem(Problem.RECORDS_MISSING, null);
    }

    @Test
    void reorderedRecordsAreDetected() {
        List<AuditRecord> chain = write(3);
        long first = chain.get(0).getId();
        long second = chain.get(1).getId();
        jdbc.update("update audit_records set id = -1 where id = ?", first);
        jdbc.update("update audit_records set id = ? where id = ?", first, second);
        jdbc.update("update audit_records set id = ? where id = -1", second);

        assertProblem(Problem.ORDER_CHANGED, first);
    }

    @Test
    void renumberingRecordsToHideADeletionIsDetected() {
        List<AuditRecord> chain = write(3);
        delete(chain.get(1));
        jdbc.update("update audit_records set sequence_number = 2, previous_hash = ? where id = ?",
                chain.get(0).getRecordHash(), chain.get(2).getId());

        assertProblem(Problem.RECORD_ALTERED, chain.get(2).getId());
    }

    @Test
    void everyChainedFieldIsProtected() {
        for (String change : List.of(
                "actor = 'mallory'", "actor_roles = 'ADMIN'", "action = 'REJECT'", "source = 'x'", "details = 'x'",
                "event_type = 'USER'", "previous_hash = record_hash", "record_hash = previous_hash",
                "record_signature = 'AAAA'", "sequence_number = 99",
                // Make a chained record look like one from before the chain.
                "sequence_number = null, previous_hash = null, actor_roles = null",
                // Move text from one field to the next.
                "source = 'reporting', details = '-service|caseId=1'")) {
            clear();
            long id = auditService.recordSystemEvent(
                    "asha", "REVIEWER", "APPROVE", "reporting-service", "caseId=1").getId();
            assertTrue(verifyService.verifyChain().passed());
            jdbc.update("update audit_records set " + change + " where id = ?", id);

            assertProblem(Problem.RECORD_ALTERED, id);
        }
    }

    @Test
    void deletedOrAlteredChainHeadIsDetectedAndNotReplacedByTheNextWrite() {
        write(2);
        jdbc.update("update audit_chain_head set last_sequence = 1");
        assertProblem(Problem.CHAIN_HEAD_INVALID, null);
        assertThrows(IllegalStateException.class, () -> write(1));

        jdbc.update("delete from audit_chain_head");
        assertProblem(Problem.CHAIN_HEAD_INVALID, null);
        assertThrows(IllegalStateException.class, () -> write(1));
        assertEquals(2, records.count());
    }

    @Test
    void recordsFromBeforeTheChainStayValidAndAreProtectedOnceItStarts() {
        AuditRecord oldest = writeUnchained("LOGIN");
        AuditRecord older = writeUnchained("APPROVE");
        assertTrue(verifyService.verifyChain().passed());

        AuditRecord first = write(1).get(0);
        AuditVerifyResponse result = verifyService.verifyChain();
        assertTrue(result.passed());
        assertEquals(3, result.checked());
        assertEquals(1L, result.chainLength());

        delete(older);
        assertProblem(Problem.RECORDS_MISSING, first.getId());

        delete(first);
        delete(oldest);
        assertProblem(Problem.RECORDS_MISSING, null);
    }

    @Test
    void aGenuineOldRecordCannotBeAddedAgainLater() {
        AuditRecord old = writeUnchained("APPROVE");
        write(1);
        jdbc.update("insert into audit_records (occurred_at, event_type, actor, action, record_hash, record_signature)"
                + " select occurred_at, event_type, actor, action, record_hash, record_signature"
                + " from audit_records where id = ?", old.getId());

        long copy = jdbc.queryForObject("select max(id) from audit_records", Long.class);
        assertProblem(Problem.ORDER_CHANGED, copy);
    }

    @Test
    void withoutACheckpointFolderEventsAreStoredButTheVerificationDoesNotPass() {
        write(1);

        assertTrue(verifyService.verifyChain().passed());
        AuditVerifyResponse result = verifyService.verifyAll();
        assertEquals(false, result.passed());
        assertEquals(Problem.CHECKPOINT_NOT_CONFIGURED, result.problem());
        assertNull(result.checkpointSequence());
    }

    private void assertProblem(Problem problem, Long firstFailedId) {
        AuditVerifyResponse result = verifyService.verifyChain();
        assertEquals(false, result.passed());
        assertEquals(problem, result.problem());
        assertEquals(firstFailedId, result.firstFailedId());
    }

    private List<AuditRecord> write(int count) {
        List<AuditRecord> written = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            written.add(auditService.recordSystemEvent("asha", "REVIEWER", "APPROVE", "test", "caseId=" + i));
        }
        return written;
    }

    private void delete(AuditRecord record) {
        assertEquals(1, jdbc.update("delete from audit_records where id = ?", record.getId()));
    }

    /** Writes a record the way the service did before the chain existed. */
    private AuditRecord writeUnchained(String action) {
        AuditRecord record = new AuditRecord();
        record.setOccurredAt(Instant.parse("2026-09-06T10:00:00.123456Z"));
        record.setEventType("USER");
        record.setActor("asha");
        record.setAction(action);
        record.setRecordHash(AuditRecordHasher.createHash(record));
        record.setRecordSignature(signer.signHash(record.getRecordHash()));
        return records.saveAndFlush(record);
    }
}
