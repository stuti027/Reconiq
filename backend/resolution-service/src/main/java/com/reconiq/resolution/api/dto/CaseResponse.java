package com.reconiq.resolution.api.dto;

import com.reconiq.resolution.port.CaseSnapshot;
import com.reconiq.resolution.port.CaseState;

import java.math.BigDecimal;
import java.util.List;

public record CaseResponse(
        String caseId,
        CaseState state,
        List<String> transactionIds,
        BigDecimal discrepancyAmount,
        BigDecimal anomalyScore
) {

    public static CaseResponse from(CaseSnapshot snapshot) {
        return new CaseResponse(
                snapshot.caseId(),
                snapshot.state(),
                snapshot.transactionIds(),
                snapshot.discrepancyAmount(),
                snapshot.anomalyScore()
        );
    }
}
