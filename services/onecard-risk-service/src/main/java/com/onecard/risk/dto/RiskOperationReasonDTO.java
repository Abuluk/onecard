package com.onecard.risk.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RiskOperationReasonDTO(@NotBlank @Size(max = 256) String reason) { }
