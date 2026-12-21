package com.reconciliation.service;

import com.reconciliation.model.MatchingState;
import com.reconciliation.repository.MatchResultRepository;
import com.reconciliation.repository.RedisMatchingStateRepository;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class MatchingStateServiceTest {

    @Test
    void shouldUsePostgresSuccessfulResultsInsteadOfStaleRedisFlags() {
        RedisMatchingStateRepository redis = mock(RedisMatchingStateRepository.class);
        MatchResultRepository results = mock(MatchResultRepository.class);
        when(results.getSuccessfullyReconciledEventIds())
                .thenReturn(Set.of("event-confirmed-matched"));

        MatchingStateService service = new MatchingStateService(redis, results);
        MatchingState state = service.getState();

        assertTrue(state.isReconciled("event-confirmed-matched"));
        assertTrue(!state.isReconciled("event-stale-redis-only"));
        verify(redis).replaceReconciledEventIds(
                Set.of("event-confirmed-matched"));
    }
}
