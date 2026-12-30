package com.reconiq.resolution.port;

import java.util.List;
import java.util.Optional;

/** Requests to Phase 4, kept until Phase 4 has accepted them. */
public interface InvestigationRequestPort {

    /** Saves a request as not sent yet, in place of the case's previous one. */
    void save(InvestigationRequest request);

    Optional<InvestigationRequest> findByCaseId(String caseId);

    /** Requests Phase 4 has not accepted yet, oldest first, of cases that still wait for an investigation. */
    List<InvestigationRequest> findUnsent(int limit);

    /** Does nothing when the case has been reopened since this request was read. */
    void markSent(InvestigationRequest request);
}
