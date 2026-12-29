package com.reconciliation.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reconciliation.model.MatchingResult;
import com.sun.net.httpserver.HttpServer;

class PhaseThreeCaseClientTest {

    /** Phase 4 and Phase 5 look these up, so what they are must not change unnoticed: transaction IDs, not event IDs. */
    @Test
    void sendsTheTransactionIdsOfBothSidesOnce() throws Exception {
        AtomicReference<JsonNode> received = new AtomicReference<>();
        HttpServer phase5 = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        phase5.createContext("/api/v1/cases", exchange -> {
            received.set(new ObjectMapper().readTree(exchange.getRequestBody()));
            exchange.sendResponseHeaders(201, -1);
            exchange.close();
        });
        phase5.start();
        try {
            MatchingResult unmatched = new MatchingResult(
                    "UNMATCHED", "TXN-2,TXN-1", "TXN-1,BANK-1", "NO_MATCH", 0.0, 0, "no match");

            assertTrue(new PhaseThreeCaseClient("http://127.0.0.1:" + phase5.getAddress().getPort())
                    .createCase(unmatched));
        } finally {
            phase5.stop(0);
        }

        assertEquals("[\"BANK-1\",\"TXN-1\",\"TXN-2\"]", received.get().path("transactionIds").toString());
        assertEquals("PHASE_3", received.get().path("sourcePhase").asText());
    }
}
