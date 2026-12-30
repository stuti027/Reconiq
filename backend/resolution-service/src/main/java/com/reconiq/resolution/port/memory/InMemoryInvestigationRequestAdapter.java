package com.reconiq.resolution.port.memory;

import com.reconiq.resolution.port.InvestigationRequest;
import com.reconiq.resolution.port.InvestigationRequestPort;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

final class InMemoryInvestigationRequestAdapter implements InvestigationRequestPort {

    private final Map<String, InvestigationRequest> requests = new HashMap<>();
    private final Map<String, InvestigationRequest> unsent = new LinkedHashMap<>();

    @Override
    public synchronized void save(InvestigationRequest request) {
        requests.put(request.caseId(), request);
        unsent.put(request.caseId(), request);
    }

    @Override
    public synchronized Optional<InvestigationRequest> findByCaseId(String caseId) {
        return Optional.ofNullable(requests.get(caseId));
    }

    @Override
    public synchronized List<InvestigationRequest> findUnsent(int limit) {
        return unsent.values().stream().limit(limit).toList();
    }

    @Override
    public synchronized void markSent(InvestigationRequest request) {
        unsent.remove(request.caseId(), request);
    }
}
