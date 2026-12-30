package com.reconciliation.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reconciliation.model.MatchingResult;
import com.sun.net.httpserver.HttpServer;

class PhaseThreeCaseClientTest {

    /** Phase 4 and Phase 5 look these up, so what they are must not change unnoticed: event IDs, not transaction IDs. */
    @Test
    void sendsTheEventIdsOfBothSidesOnce() throws Exception {
        MatchingResult unmatched = unmatched();
        unmatched.setGatewayEventId("evt-2,evt-1");
        unmatched.setBankEventId("evt-1,evt-bank-1");
        AtomicReference<JsonNode> received = new AtomicReference<>();

        assertTrue(createCase(unmatched, received));

        assertEquals("[\"evt-1\",\"evt-2\",\"evt-bank-1\"]", received.get().path("transactionIds").toString());
        assertEquals("PHASE_3", received.get().path("sourcePhase").asText());
    }

    /** The group stays pending and is tried again, instead of opening a case nobody can look up. */
    @Test
    void createsNoCaseFromTransactionIdsAlone() throws Exception {
        AtomicReference<JsonNode> received = new AtomicReference<>();

        assertFalse(createCase(unmatched(), received));

        assertNull(received.get());
    }

    private static MatchingResult unmatched() {
        return new MatchingResult(
                "UNMATCHED", "TXN-2,TXN-1", "TXN-1,BANK-1", "NO_MATCH", 0.0, 0, "no match");
    }

    private static boolean createCase(
            MatchingResult result, AtomicReference<JsonNode> received) throws Exception {
        HttpServer phase5 = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        phase5.createContext("/api/v1/cases", exchange -> {
            received.set(new ObjectMapper().readTree(exchange.getRequestBody()));
            exchange.sendResponseHeaders(201, -1);
            exchange.close();
        });
        phase5.start();
        try {
            return new PhaseThreeCaseClient("http://127.0.0.1:" + phase5.getAddress().getPort())
                    .createCase(result);
        } finally {
            phase5.stop(0);
        }
    }
}
