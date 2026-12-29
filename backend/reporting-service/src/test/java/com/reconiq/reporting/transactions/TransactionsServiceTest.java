package com.reconiq.reporting.transactions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.reconiq.reporting.common.PageParams;
import com.reconiq.reporting.common.SourceNotReadyException;
import com.reconiq.reporting.common.SourceTables;
import com.reconiq.reporting.ingestion.IngestionSource;
import com.reconiq.reporting.matching.MatchingService;
import com.reconiq.reporting.transactions.TransactionDtos.CanonicalRow;

class TransactionsServiceTest {

    private final TransactionsRepository repository = mock(TransactionsRepository.class);
    private final IngestionSource ingestion = mock(IngestionSource.class);
    private final SourceTables tables = mock(SourceTables.class);
    private final MatchingService matching = mock(MatchingService.class);
    private final TransactionsService service = new TransactionsService(repository, ingestion, tables, matching);
    private final ObjectMapper mapper = new ObjectMapper();
    private final TransactionFilter none = TransactionFilter.of(null, null, null, null, null, null, null, null);

    private String json(Object value) throws Exception {
        return mapper.writeValueAsString(value);
    }

    @Test
    void withoutPhase2sTableEveryEndpointIs503AndNothingIsQueried() {
        when(tables.exists(SourceTables.CANONICAL)).thenReturn(false);

        assertThatThrownBy(() -> service.stats(none)).isInstanceOf(SourceNotReadyException.class);
        assertThatThrownBy(() -> service.list(none, TransactionSort.DEFAULT, PageParams.of(null, null)))
                .isInstanceOf(SourceNotReadyException.class);
        assertThatThrownBy(() -> service.detail("evt_gw_curr_001")).isInstanceOf(SourceNotReadyException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void filteringByMatchResultNeedsPhase3sTableButTheListWithoutItDoesNot() {
        when(tables.exists(SourceTables.CANONICAL)).thenReturn(true);
        when(matching.isAvailable()).thenReturn(false);
        TransactionFilter matched = TransactionFilter.of(null, null, null, null, null, null, null, "matched");

        assertThatThrownBy(() -> service.list(matched, TransactionSort.DEFAULT, PageParams.of(null, null)))
                .isInstanceOf(SourceNotReadyException.class);
        assertThat(service.list(none, TransactionSort.DEFAULT, PageParams.of(null, null)).items()).isEmpty();
    }

    @Test
    void withoutPhase1sTableTheLatencyAndRawPartsAreSourceNotReady() throws Exception {
        when(tables.exists(SourceTables.CANONICAL)).thenReturn(true);
        when(ingestion.isAvailable()).thenReturn(false);
        when(repository.findByEventId("evt_1")).thenReturn(Optional.of(new CanonicalRow("evt_1", "TXN1", "BANK",
                Instant.parse("2026-08-20T00:00:00Z"), null, null, null, null, "SETTLED", "COMPLETED", null, null,
                null, null, Instant.parse("2026-11-13T15:50:01Z"))));

        assertThat(json(service.stats(none).normalizationLatency()))
                .isEqualTo("{\"available\":false,\"reason\":\"SOURCE_NOT_READY\"}");
        assertThat(json(service.detail("evt_1").raw()))
                .isEqualTo("{\"available\":false,\"reason\":\"SOURCE_NOT_READY\"}");
    }

    @Test
    void noPairedRowsMeansNoDataYetAndAMissingRawRowIsRawEventNotFound() throws Exception {
        when(tables.exists(SourceTables.CANONICAL)).thenReturn(true);
        when(ingestion.isAvailable()).thenReturn(true);
        when(ingestion.normalizationLatency(any())).thenReturn(Optional.empty());
        when(ingestion.findRaw("evt_1")).thenReturn(Optional.empty());
        when(repository.findByEventId("evt_1")).thenReturn(Optional.of(new CanonicalRow("evt_1", "TXN1", "BANK",
                Instant.parse("2026-08-20T00:00:00Z"), null, null, null, null, "SETTLED", "COMPLETED", null, null,
                null, null, Instant.parse("2026-11-13T15:50:01Z"))));

        assertThat(json(service.stats(none).normalizationLatency()))
                .isEqualTo("{\"available\":false,\"reason\":\"NO_DATA_YET\"}");
        assertThat(json(service.detail("evt_1").raw()))
                .isEqualTo("{\"available\":false,\"reason\":\"RAW_EVENT_NOT_FOUND\"}");
    }
}
