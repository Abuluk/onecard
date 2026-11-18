package com.onecard.account.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateAccountDTO(
        @NotBlank @Size(max = 128) String operationId,
        @NotBlank @Size(max = 64) String subjectSource,
        @NotBlank @Size(max = 128) String subjectRef,
        @NotNull CurrencyCode currency) {
}
