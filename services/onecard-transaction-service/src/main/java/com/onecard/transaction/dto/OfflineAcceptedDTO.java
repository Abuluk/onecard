package com.onecard.transaction.dto;

import com.onecard.account.api.dto.CurrencyCode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public record OfflineAcceptedDTO(@NotBlank @Size(max = 128) String operationId,
        @NotBlank @Size(max = 64) String tenantId, @NotBlank @Size(max = 64) String terminalId,
        @Positive long localSequence, @NotNull UUID reservationId, @NotNull UUID accountId, @NotNull UUID cardId,
        @NotBlank @Pattern(regexp = "^(?!0+\\.00$)\\d{1,17}\\.\\d{2}$") String amount,
        @NotNull CurrencyCode currency, @Positive long tokenVersion, @NotNull Instant occurredAt) {
}
