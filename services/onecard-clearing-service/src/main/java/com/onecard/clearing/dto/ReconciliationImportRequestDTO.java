package com.onecard.clearing.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;

public record ReconciliationImportRequestDTO(
        @NotBlank @Size(max = 64) String channelId,
        @NotBlank @Size(max = 128) String batchId,
        @NotBlank @Size(max = 256) String objectRef,
        @NotBlank @Pattern(regexp = "(?i)^[a-f0-9]{64}$") String objectSha256,
        @NotNull @PositiveOrZero Integer rowCount,
        @NotNull LocalDate businessDay,
        UUID recheckOfImportId,
        @Size(max = 512) String recheckReason) {
}
