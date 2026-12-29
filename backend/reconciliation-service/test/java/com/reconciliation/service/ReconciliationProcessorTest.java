
package com.reconciliation.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.reconciliation.model.CanonicalTransactionRecord;
import com.reconciliation.model.MatchingResult;
import com.reconciliation.model.MatchingState;

class ReconciliationProcessorTest {

    private ReconciliationProcessor processor;
    private MatchingState state;

    @BeforeEach
    void setUp() {
        processor = new ReconciliationProcessor();
        state = new MatchingState();
    }

    @Test
    void shouldMatchGatewayAndBankTransaction() {

        CanonicalTransactionRecord gateway = transaction(
                "event-gateway-001",
                "TXN-001",
                "PAYMENT_GATEWAY",
                "REF-001",
                "1000.00"
        );

        CanonicalTransactionRecord bank = transaction(
                "event-bank-001",
                "TXN-001",
                "BANK",
                "REF-001",
                "1000.00"
        );

        state.addGatewayTransaction(gateway);

        List<MatchingResult> results =
                processor.process(bank, state);

        assertFalse(results.isEmpty());
        assertEquals("MATCHED", results.get(0).getStatus());
    }

    @Test
    void shouldReturnUnmatchedWhenNoCounterpartyExists() {

        CanonicalTransactionRecord gateway = transaction(
                "event-unmatched-001",
                "TXN-UNMATCHED",
                "PAYMENT_GATEWAY",
                "REF-NOMATCH",
                "777.00"
        );

        List<MatchingResult> results =
                processor.process(gateway, state);

        assertFalse(results.isEmpty());
        assertEquals("UNMATCHED", results.get(0).getStatus());
    }

    @Test
    void shouldNotProcessAnAlreadyReconciledEventAgain() {

        CanonicalTransactionRecord bank = transaction(
                "event-already-matched",
                "TXN-ALREADY-MATCHED",
                "BANK",
                "REF-ALREADY-MATCHED",
                "500.00"
        );

        state.markReconciled(bank.getEventId());

        List<MatchingResult> results =
                processor.process(bank, state);

        assertEquals(0, results.size());
    }

    @Test
    void shouldDetectDuplicateFromSameSource() {

        CanonicalTransactionRecord first = transaction(
                "event-duplicate-001",
                "TXN-DUP-001",
                "PAYMENT_GATEWAY",
                "REF-DUP-001",
                "500.00"
        );

        CanonicalTransactionRecord duplicate = transaction(
                "event-duplicate-002",
                "TXN-DUP-001",
                "PAYMENT_GATEWAY",
                "REF-DUP-001",
                "500.00"
        );

        state.addGatewayTransaction(first);

        List<MatchingResult> results =
                processor.process(duplicate, state);

        assertFalse(results.isEmpty());
        assertEquals("DUPLICATE", results.get(0).getStatus());
    }

    @Test
    void shouldDetectDuplicateWhenReferenceKeyMatches() {

        CanonicalTransactionRecord first = transaction(
                "event-reference-key-001",
                "TXN-REF-001",
                "PAYMENT_GATEWAY",
                "PAY-2026082277881",
                "500.00"
        );

        CanonicalTransactionRecord duplicate = transaction(
                "event-reference-key-002",
                "TXN-REF-002",
                "PAYMENT_GATEWAY",
                "PAY2026082277881",
                "500.00"
        );

        first.setReferenceKey("PAY2026082277881");
        duplicate.setReferenceKey("PAY2026082277881");

        state.addGatewayTransaction(first);

        List<MatchingResult> results =
                processor.process(duplicate, state);

        assertFalse(results.isEmpty());
        assertEquals("DUPLICATE", results.get(0).getStatus());
        assertEquals(
                "Duplicate reference key",
                results.get(0).getDiscrepancyDetails()
        );
    }

    @Test
    void shouldFallBackToOneToOneWhenGroupedSettlementDoesNotMatch() {

        CanonicalTransactionRecord gateway = transaction(
                "event-gateway-grouped",
                "TXN-GROUPED",
                "PAYMENT_GATEWAY",
                "REF-GROUPED",
                "1000.00"
        );

        CanonicalTransactionRecord matchingBank = transaction(
                "event-bank-matching",
                "TXN-GROUPED",
                "BANK",
                "REF-GROUPED",
                "1000.00"
        );

        CanonicalTransactionRecord extraBank = transaction(
                "event-bank-extra",
                "TXN-EXTRA",
                "BANK",
                "REF-EXTRA",
                "500.00"
        );

        gateway.setSettlementId("SETTLE-GROUPED");
        matchingBank.setSettlementId("SETTLE-GROUPED");
        extraBank.setSettlementId("SETTLE-GROUPED");

        state.addBankTransaction(matchingBank);
        state.addBankTransaction(extraBank);

        List<MatchingResult> results =
                processor.process(gateway, state);

        assertFalse(results.isEmpty());
        assertEquals("MATCHED", results.get(0).getStatus());
        assertEquals(
                "TXN-GROUPED",
                results.get(0).getGatewayTransactionId()
        );
        assertEquals(
                "TXN-GROUPED",
                results.get(0).getBankTransactionId()
        );

        assertTrue(state.isReconciled(gateway.getEventId()));
        assertTrue(state.isReconciled(matchingBank.getEventId()));
        assertFalse(state.isReconciled(extraBank.getEventId()));
    }

    @Test
    void shouldMatchOneGatewayTransactionWithTwoBankSettlementParts() {

        CanonicalTransactionRecord gateway = transaction(
                "event-gateway-split-001",
                "GATEWAY-SPLIT-001",
                "PAYMENT_GATEWAY",
                "GATEWAY-REF-001",
                "10000.00"
        );

        CanonicalTransactionRecord bankPartOne = transaction(
                "event-bank-split-001",
                "BANK-PART-001",
                "BANK",
                "BANK-REF-001",
                "6000.00"
        );

        CanonicalTransactionRecord bankPartTwo = transaction(
                "event-bank-split-002",
                "BANK-PART-002",
                "BANK",
                "BANK-REF-002",
                "4000.00"
        );

        gateway.setSettlementId("SET-SPLIT-001");
        bankPartOne.setSettlementId("SET-SPLIT-001");
        bankPartTwo.setSettlementId("SET-SPLIT-001");

        state.addBankTransaction(bankPartOne);
        state.addBankTransaction(bankPartTwo);

        List<MatchingResult> results =
                processor.process(gateway, state);

        assertFalse(results.isEmpty());

        MatchingResult result = results.get(0);

        assertEquals("MATCHED", result.getStatus());
        assertEquals("1_TO_MANY", result.getMatchingStrategy());
        assertEquals(
                "GATEWAY-SPLIT-001",
                result.getGatewayTransactionId()
        );
        assertEquals(
                "BANK-PART-001,BANK-PART-002",
                result.getBankTransactionId()
        );

        assertTrue(state.isReconciled(gateway.getEventId()));
        assertTrue(state.isReconciled(bankPartOne.getEventId()));
        assertTrue(state.isReconciled(bankPartTwo.getEventId()));
    }

    @Test
    void shouldMatchTwoGatewaySettlementPartsWithOneBankTransaction() {

        CanonicalTransactionRecord gatewayPartOne = transaction(
                "event-gateway-many-001",
                "GATEWAY-PART-001",
                "PAYMENT_GATEWAY",
                "GATEWAY-REF-001",
                "4000.00"
        );

        CanonicalTransactionRecord gatewayPartTwo = transaction(
                "event-gateway-many-002",
                "GATEWAY-PART-002",
                "PAYMENT_GATEWAY",
                "GATEWAY-REF-002",
                "6000.00"
        );

        CanonicalTransactionRecord bank = transaction(
                "event-bank-many-001",
                "BANK-COMBINED-001",
                "BANK",
                "BANK-REF-001",
                "10000.00"
        );

        gatewayPartOne.setSettlementId("SET-MANY-001");
        gatewayPartTwo.setSettlementId("SET-MANY-001");
        bank.setSettlementId("SET-MANY-001");

        state.addGatewayTransaction(gatewayPartOne);
        state.addGatewayTransaction(gatewayPartTwo);

        List<MatchingResult> results =
                processor.process(bank, state);

        assertFalse(results.isEmpty());

        MatchingResult result = results.get(0);

        assertEquals("MATCHED", result.getStatus());
        assertEquals("MANY_TO_1", result.getMatchingStrategy());
        assertEquals(
                "GATEWAY-PART-001,GATEWAY-PART-002",
                result.getGatewayTransactionId()
        );
        assertEquals(
                "BANK-COMBINED-001",
                result.getBankTransactionId()
        );

        assertTrue(state.isReconciled(gatewayPartOne.getEventId()));
        assertTrue(state.isReconciled(gatewayPartTwo.getEventId()));
        assertTrue(state.isReconciled(bank.getEventId()));
    }

    private CanonicalTransactionRecord transaction(
            String eventId,
            String transactionId,
            String source,
            String referenceId,
            String amount) {

        CanonicalTransactionRecord tx =
                new CanonicalTransactionRecord();

        tx.setEventId(eventId);
        tx.setTransactionId(transactionId);
        tx.setSource(source);
        tx.setEventTimestamp(
                Instant.parse("2026-09-30T10:00:00Z")
        );
        tx.setReferenceId(referenceId);
        tx.setReferenceKey(referenceId);
        tx.setTransactionType("PAYMENT");
        tx.setAmount(new BigDecimal(amount));
        tx.setCurrency("INR");
        tx.setStatus("SUCCESS");
        tx.setCanonicalStatus("COMPLETED");
        tx.setMerchantId("MERCHANT-001");
        tx.setCustomerId("CUSTOMER-001");
        tx.setSettlementId("SETTLE-001");
        tx.setDescription("Test transaction");

        return tx;
    }
}
