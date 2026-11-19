package com.onecard.risk.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public record AddBlacklistDTO(
        @NotNull BlacklistSubjectType subjectType,
        @NotNull UUID subjectId,
        @NotNull Instant activeFrom,
        Instant activeUntil,
        @NotBlank @Size(max = 256) String reason) {
}
