package com.onecard.payment.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public record PaymentIntentDTO(
        @NotBlank @Size(max = 128) String operationId,
        @NotNull UUID accountId,
        @NotBlank @Pattern(regexp = "^(?!0+\\.00$)\\d{1,17}\\.\\d{2}$") String amount,
        @NotNull PaymentCreditCurrency currency,
        @NotBlank @Size(max = 64) String channelId,
        @NotBlank @Size(max = 128) String merchantOrderNo,
        @NotNull Instant expiresAt) {
}
