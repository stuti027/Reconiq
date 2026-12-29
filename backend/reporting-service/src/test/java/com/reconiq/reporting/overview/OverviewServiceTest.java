package com.reconiq.reporting.overview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.reconiq.reporting.common.Available;
import com.reconiq.reporting.common.KeyCount;
import com.reconiq.reporting.common.Rates;
import com.reconiq.reporting.common.SourceTables;
import com.reconiq.reporting.common.UnavailableReason;
import com.reconiq.reporting.ingestion.IngestionSource;
import com.reconiq.reporting.matching.MatchingService;

class OverviewServiceTest {

    private final OverviewRepository repository = mock(OverviewRepository.class);
    private final IngestionSource ingestion = mock(IngestionSource.class);
    private final SourceTables tables = mock(SourceTables.class);
    private final MatchingService matching = mock(MatchingService.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-30T10:00:00Z"), ZoneOffset.UTC);
    private final OverviewService service = new OverviewService(repository, ingestion, tables, matching, clock);
    // Same date setting as Spring Boot's own mapper: instants as ISO text, not numbers.
    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    @BeforeEach
    void matchedCounts() {
        when(matching.matchRate(197)).thenReturn(Available.of(0.5));
        when(matching.matchRate(0)).thenReturn(Available.unavailable(UnavailableReason.NO_DATA_YET));
        when(matching.matchedTransactions()).thenReturn(Available.of(98L));
    }

    private Map<?, ?> json(Object value) throws Exception {
        return mapper.readValue(mapper.writeValueAsString(value), Map.class);
    }

    @Test
    void missingTablesAreSourceNotReadyAndNeverQueried() throws Exception {
        when(ingestion.isAvailable()).thenReturn(false);
        when(tables.exists(anyString())).thenReturn(false);

        Map<?, ?> body = json(service.overview());

        Map<String, Object> notReady = Map.of("available", false, "reason", "SOURCE_NOT_READY");
        for (String field : List.of("eventsIngested", "canonicalRows", "unmappedStatuses", "casesBySourcePhase",
                "resultsByStatus", "agentResolutionRate", "deliveryBacklog", "failedLast24h", "transactionsPerDay")) {
            assertThat(body.get(field)).as(field).isEqualTo(notReady);
        }
        verify(ingestion, never()).countEvents();
        verify(repository, never()).countCanonical();
        verify(repository, never()).resultTotals();
    }

    @Test
    void withoutCanonicalRowsMatchRateIsNotReadyAndClosedCasesWaitForPhase5() throws Exception {
        when(tables.exists(anyString())).thenReturn(false);

        Map<?, ?> body = json(service.overview());

        assertThat(body.get("matchRate")).isEqualTo(Map.of("available", false, "reason", "SOURCE_NOT_READY"));
        assertThat(body.get("closedCases")).isEqualTo(Map.of("available", false, "reason", "PHASE5_NOT_PERSISTED"));
        assertThat(body.get("generatedAt")).isEqualTo("2026-11-30T10:00:00Z");
    }

    @Test
    void noResultsYetMeansNoDataYetNotZero() throws Exception {
        when(tables.exists(SourceTables.CASES)).thenReturn(true);
        when(repository.resultTotals()).thenReturn(new OverviewRepository.ResultTotals(0, 0, 0));
        when(repository.deliveryBacklog()).thenReturn(new OverviewRepository.Backlog(0, null));
        when(repository.casesBySourcePhase()).thenReturn(List.of());
        when(repository.resultsByStatus()).thenReturn(List.of());

        Map<?, ?> body = json(service.overview());

        assertThat(body.get("agentResolutionRate")).isEqualTo(Map.of("available", false, "reason", "NO_DATA_YET"));
        Map<String, Object> emptyBacklog = new HashMap<>();
        emptyBacklog.put("count", 0);
        emptyBacklog.put("oldestAgeSeconds", null);
        assertThat(body.get("deliveryBacklog")).isEqualTo(emptyBacklog);
    }

    @Test
    void resolutionRateIsResolvedOverAllResults() throws Exception {
        when(tables.exists(SourceTables.CASES)).thenReturn(true);
        when(repository.resultTotals()).thenReturn(new OverviewRepository.ResultTotals(2, 1, 1));
        when(repository.deliveryBacklog()).thenReturn(new OverviewRepository.Backlog(1, 1800L));
        when(repository.casesBySourcePhase()).thenReturn(List.of(new KeyCount("PHASE_3", 4)));
        when(repository.resultsByStatus()).thenReturn(List.of(new KeyCount("RESOLVED", 2)));

        Map<?, ?> body = json(service.overview());

        assertThat(body.get("agentResolutionRate")).isEqualTo(0.5);
        assertThat(body.get("deliveryBacklog")).isEqualTo(Map.of("count", 1, "oldestAgeSeconds", 1800));
        assertThat(body.get("casesBySourcePhase")).isEqualTo(List.of(Map.of("key", "PHASE_3", "count", 4)));
    }

    @Test
    void ratioRoundsToFourDecimals() {
        assertThat(Rates.ratio(2, 3)).isEqualTo(0.6667);
        assertThat(Rates.ratio(1, 3)).isEqualTo(0.3333);
        assertThat(Rates.ratio(3, 3)).isEqualTo(1.0);
    }

    @Test
    void funnelKeepsPipelineOrderAndMarksUnbuiltStages() throws Exception {
        when(ingestion.isAvailable()).thenReturn(true);
        when(ingestion.countEvents()).thenReturn(197L);
        when(tables.exists(anyString())).thenReturn(true);
        when(repository.countCanonical()).thenReturn(197L);
        when(repository.countCases()).thenReturn(5L);
        when(repository.resultTotals()).thenReturn(new OverviewRepository.ResultTotals(2, 1, 1));

        Map<?, ?> body = json(service.funnel());

        List<?> stages = (List<?>) body.get("stages");
        assertThat(field(stages, "key"))
                .isEqualTo(List.of("INGESTED", "NORMALIZED", "MATCHED", "INVESTIGATED", "RESOLVED", "CLOSED"));
        // Labels as in wireframe 02.
        assertThat(field(stages, "label")).isEqualTo(List.of("Ingested", "Canonical", "Matched",
                "Investigated", "Resolved by agent", "Closed (Phase 5)"));
        assertThat(field(stages, "count")).isEqualTo(List.of(
                197, 197, 98,
                5, 2, Map.of("available", false, "reason", "PHASE5_NOT_PERSISTED")));
    }

    static List<Object> field(List<?> items, String name) {
        return items.stream().map(item -> (Object) ((Map<?, ?>) item).get(name)).toList();
    }
}
