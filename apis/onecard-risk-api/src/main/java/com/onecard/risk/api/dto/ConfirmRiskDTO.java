package com.onecard.risk.api.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ConfirmRiskDTO(
        @NotNull RiskOutcome outcome,
        @Size(max = 256) String reason) {
}
