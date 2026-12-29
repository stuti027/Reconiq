
package com.reconciliation.consumer;

import com.reconciliation.model.CanonicalTransactionRecord;
import com.reconciliation.model.MatchingResult;
import com.reconciliation.model.MatchingState;
import com.reconciliation.repository.MatchResultRepository;
import com.reconciliation.service.CanonicalTransactionMapper;
import com.reconciliation.service.MatchingStateService;
import com.reconciliation.service.PhaseThreeCaseClient;
import com.reconciliation.service.ReconciliationProcessor;

import org.apache.avro.generic.GenericRecord;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class CanonicalTransactionConsumer {

    private final CanonicalTransactionMapper mapper;
    private final MatchingStateService matchingStateService;
    private final ReconciliationProcessor reconciliationProcessor;
    private final MatchResultRepository matchResultRepository;
    private final PhaseThreeCaseClient phaseThreeCaseClient;

    public CanonicalTransactionConsumer(
            MatchingStateService matchingStateService,
            MatchResultRepository matchResultRepository) {

        this.mapper = new CanonicalTransactionMapper();
        this.matchingStateService = matchingStateService;
        this.matchResultRepository = matchResultRepository;
        this.reconciliationProcessor = new ReconciliationProcessor();
        this.phaseThreeCaseClient = new PhaseThreeCaseClient();
    }

    @KafkaListener(
            topics = "${reconciliation.kafka.topic:txn.canonical}",
            groupId = "${spring.kafka.consumer.group-id:reconciliation-service}"
    )
    public void consume(
            ConsumerRecord<String, GenericRecord> record) {

        if (record == null || record.value() == null) {
            return;
        }

        CanonicalTransactionRecord transaction =
                mapper.map(record.value());

        if (transaction == null) {
            return;
        }

        matchingStateService.addTransaction(transaction);

        MatchingState state = matchingStateService.getState();

        List<MatchingResult> results =
                reconciliationProcessor.process(transaction, state);

        matchResultRepository.saveResults(results, transaction, state);

        matchingStateService.persistReconciled(state);

        for (MatchingResult result : results) {

            System.out.println(
                    "Reconciliation result: " +
                    result.getStatus() +
                    " | Strategy: " +
                    result.getMatchingStrategy() +
                    " | Gateway: " +
                    result.getGatewayTransactionId() +
                    " | Bank: " +
                    result.getBankTransactionId()
            );

            if ("UNMATCHED".equals(result.getStatus())) {
                phaseThreeCaseClient.createCase(result);
            }
        }
    }
}
