package com.onecard.clearing.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;

public record ReconciliationImportDTO(
        @NotBlank @Size(max = 64) String channelId,
        @NotBlank @Size(max = 128) String batchId,
        @NotBlank @Size(max = 256) String objectRef,
        @NotBlank @Pattern(regexp = "^[0-9a-fA-F]{64}$") String objectSha256,
        @NotNull @PositiveOrZero Integer rowCount,
        @NotNull Instant from,
        @NotNull Instant to) {
}
