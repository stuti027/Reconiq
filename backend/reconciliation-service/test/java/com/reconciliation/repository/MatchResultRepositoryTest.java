
package com.reconciliation.repository;

import com.reconciliation.model.CanonicalTransactionRecord;
import com.reconciliation.model.MatchingResult;
import com.reconciliation.model.MatchingState;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class MatchResultRepositoryTest {

    @Test
    void storesOneEventPairForEachMemberOfGroupedMatch() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        MatchResultRepository repository =
                new MatchResultRepository(jdbcTemplate);

        MatchingState state = new MatchingState();

        CanonicalTransactionRecord gateway = transaction(
                "gateway-event", "gateway-txn", "PAYMENT_GATEWAY");

        CanonicalTransactionRecord bankOne = transaction(
                "bank-event-1", "bank-txn-1", "BANK");

        CanonicalTransactionRecord bankTwo = transaction(
                "bank-event-2", "bank-txn-2", "BANK");

        state.addGatewayTransaction(gateway);
        state.addBankTransaction(bankOne);
        state.addBankTransaction(bankTwo);

        repository.saveResults(
                List.of(new MatchingResult(
                        "MATCHED",
                        "gateway-txn",
                        "bank-txn-1,bank-txn-2",
                        "1_TO_MANY",
                        0.0,
                        0,
                        null)),
                gateway,
                state);

        // Two successful event-pair inserts.
        verify(jdbcTemplate, times(2)).update(
                contains("INSERT INTO reconciliation.match_results"),
                any(Object[].class));

        // Each pair removes stale unmatched rows for both sides.
        verify(jdbcTemplate, times(4)).update(
                contains("DELETE FROM reconciliation.match_results"),
                any(Object[].class));
    }

    @Test
    void storesDuplicateMarkersAgainstTheActualSourceSide() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        MatchResultRepository repository =
                new MatchResultRepository(jdbcTemplate);

        MatchingState state = new MatchingState();

        CanonicalTransactionRecord previous = transaction(
                "previous-gateway-event", "same-txn", "PAYMENT_GATEWAY");

        CanonicalTransactionRecord current = transaction(
                "current-gateway-event", "same-txn", "PAYMENT_GATEWAY");

        state.addGatewayTransaction(previous);

        repository.saveResults(
                List.of(new MatchingResult(
                        "DUPLICATE",
                        "same-txn",
                        "same-txn",
                        "DUPLICATE",
                        0.0,
                        0,
                        "Duplicate transaction ID")),
                current,
                state);

        ArgumentCaptor<Object[]> arguments =
                ArgumentCaptor.forClass(Object[].class);

        // Capture only the two INSERT operations.
        verify(jdbcTemplate, times(2)).update(
                contains("INSERT INTO reconciliation.match_results"),
                arguments.capture());

        assertEquals(
                "current-gateway-event",
                arguments.getAllValues().get(0)[0]);

        assertNull(arguments.getAllValues().get(0)[1]);

        assertEquals(
                "previous-gateway-event",
                arguments.getAllValues().get(1)[0]);

        assertNull(arguments.getAllValues().get(1)[1]);

        // Both duplicate events must have stale NO_MATCH rows removed.
        verify(jdbcTemplate, times(2)).update(
                contains("DELETE FROM reconciliation.match_results"),
                any(Object[].class));
    }

    private static CanonicalTransactionRecord transaction(
            String eventId,
            String transactionId,
            String source) {

        CanonicalTransactionRecord transaction =
                new CanonicalTransactionRecord();

        transaction.setEventId(eventId);
        transaction.setTransactionId(transactionId);
        transaction.setSource(source);

        return transaction;
    }
}
