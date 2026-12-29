
package com.reconiq.resolution.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.math.BigDecimal;
import java.util.List;

public record CreateCaseRequest(

        @NotBlank
        String caseId,

        @NotEmpty
        List<@NotBlank String> transactionIds,

        @NotNull
        @DecimalMin("0.00")
        BigDecimal discrepancyAmount,

        @DecimalMin("0.00")
        @DecimalMax("1.00")
        BigDecimal anomalyScore,

        @Valid
        AnomalyFeatures anomalyFeatures,

        @NotBlank
        @Pattern(regexp = "PHASE_3|PHASE_6")
        String sourcePhase

) {

    public CreateCaseRequest(
            String caseId,
            List<String> transactionIds,
            BigDecimal discrepancyAmount,
            BigDecimal anomalyScore,
            AnomalyFeatures anomalyFeatures) {

        this(
                caseId,
                transactionIds,
                discrepancyAmount,
                anomalyScore,
                anomalyFeatures,
                "PHASE_6"
        );
    }

    public CreateCaseRequest {
        if (sourcePhase == null || sourcePhase.isBlank()) {
            sourcePhase = "PHASE_6";
        }
    }
}
