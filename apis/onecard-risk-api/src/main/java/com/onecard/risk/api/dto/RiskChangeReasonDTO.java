package com.onecard.risk.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RiskChangeReasonDTO(@NotBlank @Size(max = 256) String reason) {
}
