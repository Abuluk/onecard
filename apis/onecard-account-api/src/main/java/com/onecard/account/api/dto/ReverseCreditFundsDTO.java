package com.onecard.account.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record ReverseCreditFundsDTO(
        @NotBlank @Size(max = 128) String operationId,
        @NotNull UUID accountId,
        @NotBlank @Size(max = 128) String originalOperationId,
        @NotBlank @Pattern(regexp = "^(?!0+\\.00$)\\d{1,17}\\.\\d{2}$") String amount,
        @NotNull CurrencyCode currency,
        @NotBlank @Size(max = 64) String sourceType,
        @NotBlank @Size(max = 128) String sourceRef,
        @NotBlank @Size(max = 256) String reason) {
}
