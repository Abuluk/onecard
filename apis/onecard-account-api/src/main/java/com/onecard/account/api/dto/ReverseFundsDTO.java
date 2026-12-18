package com.onecard.account.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record ReverseFundsDTO(
        @NotBlank @Size(max = 128) String operationId,
        @NotNull UUID accountId,
        @NotBlank @Size(max = 128) String originalOperationId,
        @NotBlank @Pattern(regexp = "^(?!0+\\.00$)\\d{1,17}\\.\\d{2}$") String amount,
        @NotNull CurrencyCode currency,
        @NotBlank @Size(max = 64) String sourceType,
        @NotBlank @Size(max = 128) String sourceRef,
        @NotBlank @Size(max = 256) String reason,
        @Size(max = 128) String operatorId) {

    public ReverseFundsDTO(String operationId, UUID accountId, String originalOperationId, String amount,
            CurrencyCode currency, String sourceType, String sourceRef, String reason) {
        this(operationId, accountId, originalOperationId, amount, currency, sourceType, sourceRef, reason, null);
    }
}
