
package com.reconciliation.service;

import com.reconciliation.model.CanonicalTransactionRecord;
import com.reconciliation.model.MatchingResult;
import com.reconciliation.model.MatchingState;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReconciliationProcessorSettlementLifecycleTest {

    private ReconciliationProcessor processor;
    private MatchingState state;

    @BeforeEach
    void setUp() {
        processor = new ReconciliationProcessor();
        state = new MatchingState();
    }

    @Test
    void shouldMatchWhenSecondBankSettlementPartArrives() {

        CanonicalTransactionRecord gateway = transaction(
                "event-gateway-lifecycle-001",
                "GATEWAY-LIFECYCLE-001",
                "PAYMENT_GATEWAY",
                "GATEWAY-REF-001",
                "10000.00",
                "SET-LIFECYCLE-001"
        );

        CanonicalTransactionRecord firstBankPart = transaction(
                "event-bank-lifecycle-001",
                "BANK-LIFECYCLE-PART-001",
                "BANK",
                "BANK-REF-001",
                "6000.00",
                "SET-LIFECYCLE-001"
        );

        CanonicalTransactionRecord secondBankPart = transaction(
                "event-bank-lifecycle-002",
                "BANK-LIFECYCLE-PART-002",
                "BANK",
                "BANK-REF-002",
                "4000.00",
                "SET-LIFECYCLE-001"
        );

        state.addGatewayTransaction(gateway);
        state.addBankTransaction(firstBankPart);

        List<MatchingResult> firstResults =
                processor.process(firstBankPart, state);

        assertFalse(firstResults.isEmpty());
        assertEquals("UNMATCHED", firstResults.get(0).getStatus());

        assertFalse(state.isReconciled(gateway.getEventId()));
        assertFalse(state.isReconciled(firstBankPart.getEventId()));

        state.addBankTransaction(secondBankPart);

        List<MatchingResult> finalResults =
                processor.process(secondBankPart, state);

        assertFalse(finalResults.isEmpty());

        MatchingResult result = finalResults.get(0);

        assertEquals("MATCHED", result.getStatus());
        assertEquals("1_TO_MANY", result.getMatchingStrategy());

        assertEquals(
                "GATEWAY-LIFECYCLE-001",
                result.getGatewayTransactionId()
        );

        assertEquals(
                "BANK-LIFECYCLE-PART-001,BANK-LIFECYCLE-PART-002",
                result.getBankTransactionId()
        );

        assertTrue(state.isReconciled(gateway.getEventId()));
        assertTrue(state.isReconciled(firstBankPart.getEventId()));
        assertTrue(state.isReconciled(secondBankPart.getEventId()));
    }

    @Test
    void shouldMatchWhenSecondGatewaySettlementPartArrives() {

        CanonicalTransactionRecord firstGatewayPart = transaction(
                "event-gateway-many-lifecycle-001",
                "GATEWAY-MANY-PART-001",
                "PAYMENT_GATEWAY",
                "GATEWAY-MANY-REF-001",
                "4000.00",
                "SET-MANY-LIFECYCLE-001"
        );

        CanonicalTransactionRecord secondGatewayPart = transaction(
                "event-gateway-many-lifecycle-002",
                "GATEWAY-MANY-PART-002",
                "PAYMENT_GATEWAY",
                "GATEWAY-MANY-REF-002",
                "6000.00",
                "SET-MANY-LIFECYCLE-001"
        );

        CanonicalTransactionRecord bank = transaction(
                "event-bank-many-lifecycle-001",
                "BANK-MANY-COMBINED-001",
                "BANK",
                "BANK-MANY-REF-001",
                "10000.00",
                "SET-MANY-LIFECYCLE-001"
        );

        state.addGatewayTransaction(firstGatewayPart);
        state.addBankTransaction(bank);

        List<MatchingResult> firstResults =
                processor.process(firstGatewayPart, state);

        assertFalse(firstResults.isEmpty());
        assertEquals("UNMATCHED", firstResults.get(0).getStatus());

        assertFalse(state.isReconciled(firstGatewayPart.getEventId()));
        assertFalse(state.isReconciled(bank.getEventId()));

        state.addGatewayTransaction(secondGatewayPart);

        List<MatchingResult> finalResults =
                processor.process(secondGatewayPart, state);

        assertFalse(finalResults.isEmpty());

        MatchingResult result = finalResults.get(0);

        assertEquals("MATCHED", result.getStatus());
        assertEquals("MANY_TO_1", result.getMatchingStrategy());

        assertEquals(
                "GATEWAY-MANY-PART-001,GATEWAY-MANY-PART-002",
                result.getGatewayTransactionId()
        );

        assertEquals(
                "BANK-MANY-COMBINED-001",
                result.getBankTransactionId()
        );

        assertTrue(state.isReconciled(firstGatewayPart.getEventId()));
        assertTrue(state.isReconciled(secondGatewayPart.getEventId()));
        assertTrue(state.isReconciled(bank.getEventId()));
    }

    @Test
    void shouldNotReuseAlreadyReconciledSettlementMember() {

        CanonicalTransactionRecord gateway = transaction(
                "event-gateway-stale-001",
                "GATEWAY-STALE-001",
                "PAYMENT_GATEWAY",
                "GATEWAY-STALE-REF",
                "10000.00",
                "SET-STALE-001"
        );

        CanonicalTransactionRecord alreadyReconciledBank = transaction(
                "event-bank-stale-001",
                "BANK-STALE-001",
                "BANK",
                "BANK-STALE-REF-001",
                "4000.00",
                "SET-STALE-001"
        );

        CanonicalTransactionRecord newBank = transaction(
                "event-bank-stale-002",
                "BANK-STALE-002",
                "BANK",
                "BANK-STALE-REF-002",
                "6000.00",
                "SET-STALE-001"
        );

        state.addGatewayTransaction(gateway);
        state.addBankTransaction(alreadyReconciledBank);
        state.addBankTransaction(newBank);

        state.markReconciled(alreadyReconciledBank.getEventId());

        List<MatchingResult> results =
                processor.process(gateway, state);

        assertFalse(results.isEmpty());
        assertEquals("UNMATCHED", results.get(0).getStatus());

        assertTrue(
                state.isReconciled(alreadyReconciledBank.getEventId())
        );

        assertFalse(state.isReconciled(gateway.getEventId()));
        assertFalse(state.isReconciled(newBank.getEventId()));
    }

    private CanonicalTransactionRecord transaction(
            String eventId,
            String transactionId,
            String source,
            String referenceId,
            String amount,
            String settlementId) {

        CanonicalTransactionRecord transaction =
                new CanonicalTransactionRecord();

        transaction.setEventId(eventId);
        transaction.setTransactionId(transactionId);
        transaction.setSource(source);
        transaction.setReferenceId(referenceId);
        transaction.setReferenceKey(referenceId);
        transaction.setAmount(new BigDecimal(amount));
        transaction.setCurrency("INR");
        transaction.setEventTimestamp(
                Instant.parse("2026-12-29T10:00:00Z")
        );
        transaction.setTransactionType("PAYMENT");
        transaction.setStatus("SUCCESS");
        transaction.setCanonicalStatus("COMPLETED");
        transaction.setSettlementId(settlementId);

        return transaction;
    }
}
