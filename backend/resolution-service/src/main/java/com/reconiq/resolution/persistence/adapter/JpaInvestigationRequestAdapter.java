package com.reconiq.resolution.persistence.adapter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.reconiq.resolution.persistence.entity.InvestigationRequestEntity;
import com.reconiq.resolution.persistence.repository.InvestigationRequestJpaRepository;
import com.reconiq.resolution.port.InvestigationRequest;
import com.reconiq.resolution.port.InvestigationRequestPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
@ConditionalOnProperty(name = "spring.datasource.url")
public class JpaInvestigationRequestAdapter implements InvestigationRequestPort {

    private static final ObjectMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build();

    private final InvestigationRequestJpaRepository repository;

    public JpaInvestigationRequestAdapter(InvestigationRequestJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional
    public void save(InvestigationRequest request) {
        repository.save(new InvestigationRequestEntity(
                request.caseId(), request.sourcePhase(), request.transactionIds(), write(request.context()),
                request.reopenCount()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<InvestigationRequest> findByCaseId(String caseId) {
        return repository.findById(caseId).map(JpaInvestigationRequestAdapter::toRequest);
    }

    @Override
    @Transactional(readOnly = true)
    public List<InvestigationRequest> findUnsent(int limit) {
        return repository.findUnsent(Limit.of(limit)).stream()
                .map(JpaInvestigationRequestAdapter::toRequest)
                .toList();
    }

    @Override
    @Transactional
    public void markSent(InvestigationRequest request) {
        repository.markSent(request.caseId(), request.reopenCount(), Instant.now());
    }

    private static InvestigationRequest toRequest(InvestigationRequestEntity entity) {
        return new InvestigationRequest(entity.getCaseId(), entity.getSourcePhase(), entity.getTransactionIds(),
                read(entity.getContext()), entity.getReopenCount());
    }

    private static String write(Map<String, Object> context) {
        try {
            return JSON.writeValueAsString(context);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("The investigation context cannot be stored as JSON", exception);
        }
    }

    private static Map<String, Object> read(String context) {
        try {
            return JSON.readValue(context, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("A stored investigation context is not valid JSON", exception);
        }
    }
}
