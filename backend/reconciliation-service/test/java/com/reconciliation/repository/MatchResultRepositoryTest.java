package com.reconciliation.repository;

import com.reconciliation.model.CanonicalTransactionRecord;
import com.reconciliation.model.MatchingResult;
import com.reconciliation.model.MatchingState;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class MatchResultRepositoryTest {

    @Test
    void storesOneEventPairForEachMemberOfGroupedMatch() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        MatchResultRepository repository = new MatchResultRepository(jdbcTemplate);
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

        verify(jdbcTemplate, times(2)).update(
                anyString(),
                any(Object[].class));
    }

    @Test
    void storesDuplicateMarkersAgainstTheActualSourceSide() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        MatchResultRepository repository = new MatchResultRepository(jdbcTemplate);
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

        org.mockito.ArgumentCaptor<Object[]> arguments =
                org.mockito.ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate, times(2)).update(anyString(), arguments.capture());
        assertEquals("current-gateway-event", arguments.getAllValues().get(0)[0]);
        assertNull(arguments.getAllValues().get(0)[1]);
        assertEquals("previous-gateway-event", arguments.getAllValues().get(1)[0]);
        assertNull(arguments.getAllValues().get(1)[1]);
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
