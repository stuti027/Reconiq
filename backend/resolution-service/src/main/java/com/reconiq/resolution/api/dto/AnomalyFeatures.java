package com.reconiq.resolution.api.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.math.BigDecimal;

public record AnomalyFeatures(

        @NotBlank
        String eventId,

        @NotNull
        @DecimalMin("0.0")
        BigDecimal amount,

        @JsonProperty("velocity_10_steps")
        @NotNull
        @Min(1)
        Integer velocity10Steps,

        @JsonProperty("amount_zscore_10_steps")
        @NotNull
        @DecimalMin("-20.0")
        @DecimalMax("20.0")
        BigDecimal amountZscore10Steps,

        @JsonProperty("destination_velocity_10_steps")
        @NotNull
        @Min(0)
        Integer destinationVelocity10Steps,

        @JsonProperty("destination_transaction_count")
        @NotNull
        @Min(0)
        Integer destinationTransactionCount,

        @NotBlank
        @Pattern(regexp = "CASH_IN|CASH_OUT|DEBIT|PAYMENT|TRANSFER")
        String type
) {
}
