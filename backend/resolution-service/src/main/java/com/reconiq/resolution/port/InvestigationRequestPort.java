package com.reconiq.resolution.port;

import java.util.List;

/** Requests to Phase 4, kept until Phase 4 has accepted them. */
public interface InvestigationRequestPort {

    /** Saves a request as not sent yet. */
    void save(InvestigationRequest request);

    /** Requests Phase 4 has not accepted yet, oldest first, of cases that still wait for an investigation. */
    List<InvestigationRequest> findUnsent(int limit);

    void markSent(InvestigationRequest request);
}
