package com.onecard.account.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ChangeCardStatusDTO(
        @NotBlank @Size(max = 128) String operationId,
        @NotNull CardStatus targetStatus,
        @NotBlank @Size(max = 256) String reason) {
}
