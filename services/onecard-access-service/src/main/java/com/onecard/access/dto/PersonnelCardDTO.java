package com.onecard.access.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record PersonnelCardDTO(
        @NotBlank @Size(max = 128) String credentialRef,
        @NotBlank @Size(max = 32) String maskedNumber,
        @NotBlank @Size(max = 64) String issuer,
        Instant validFrom,
        Instant validUntil) {
}
