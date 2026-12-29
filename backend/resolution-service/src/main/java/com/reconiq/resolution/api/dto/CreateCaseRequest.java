package com.reconiq.resolution.api.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.Valid;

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
        AnomalyFeatures anomalyFeatures
) {
}
