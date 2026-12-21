package com.onecard.account.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record DebitFundsDTO(
        @NotBlank @Size(max = 128) String operationId,
        @NotNull UUID accountId,
        @NotNull UUID cardId,
        @NotBlank @Pattern(regexp = "^(?!0+\\.00$)\\d{1,17}\\.\\d{2}$") String amount,
        @NotNull CurrencyCode currency,
        @NotBlank @Size(max = 64) String sourceType,
        @NotBlank @Size(max = 128) String sourceRef,
        UUID reservationId,
        @Size(max = 128) String deviceId,
        Long tokenVersion) {

    public DebitFundsDTO(String operationId, UUID accountId, UUID cardId, String amount, CurrencyCode currency,
            String sourceType, String sourceRef) {
        this(operationId, accountId, cardId, amount, currency, sourceType, sourceRef, null, null, null);
    }
}
