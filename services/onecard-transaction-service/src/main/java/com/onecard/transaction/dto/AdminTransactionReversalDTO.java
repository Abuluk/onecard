package com.onecard.transaction.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AdminTransactionReversalDTO(
        @NotBlank @Size(max = 128) String operationId,
        @NotBlank @Pattern(regexp = "^(?!0+\\.00$)\\d{1,17}\\.\\d{2}$") String amount,
        @NotBlank @Size(max = 256) String reason) {
}
