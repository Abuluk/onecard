package com.onecard.access.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record PersonnelCardUpdateDTO(
        @NotBlank @Size(max = 32) String maskedNumber,
        @NotBlank @Size(max = 64) String issuer,
        Instant validFrom,
        Instant validUntil) {
}
