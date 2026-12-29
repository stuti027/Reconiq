package com.reconciliation.service;

import com.reconciliation.model.CanonicalTransactionRecord;
import com.reconciliation.model.MatchingState;
import com.reconciliation.repository.RedisMatchingStateRepository;
import com.reconciliation.repository.MatchResultRepository;
import org.springframework.stereotype.Service;

@Service
public class MatchingStateService {

    private final RedisMatchingStateRepository repository;
    private final MatchResultRepository matchResultRepository;

    public MatchingStateService(
            RedisMatchingStateRepository repository,
            MatchResultRepository matchResultRepository) {
        this.repository = repository;
        this.matchResultRepository = matchResultRepository;
    }

    public void addTransaction(
            CanonicalTransactionRecord transaction) {

        if (transaction == null ||
                transaction.getEventId() == null ||
                transaction.getSource() == null) {
            return;
        }

        if ("PAYMENT_GATEWAY".equals(transaction.getSource())) {

            repository.saveGatewayTransaction(transaction);

        } else if ("BANK".equals(transaction.getSource())) {

            repository.saveBankTransaction(transaction);
        }
    }

    public MatchingState getState() {

        MatchingState state = new MatchingState();

        for (CanonicalTransactionRecord transaction :
                repository.getAllGatewayTransactions()) {

            state.addGatewayTransaction(transaction);
        }

        for (CanonicalTransactionRecord transaction :
                repository.getAllBankTransactions()) {

            state.addBankTransaction(transaction);
        }

        // Redis is a cache only. Older runs may have left stale IDs in its
        // reconciled set, so rebuild the set from persisted successful results.
        java.util.Set<String> reconciledIds =
                matchResultRepository.getSuccessfullyReconciledEventIds();
        repository.replaceReconciledEventIds(reconciledIds);

        for (String eventId : reconciledIds) {
            state.markReconciled(eventId);
        }

        return state;
    }

    public void persistReconciled(
            MatchingState state) {

        if (state == null) {
            return;
        }

        for (String eventId :
                state.getReconciledEventIds()) {

            repository.markReconciled(eventId);
        }
    }
}