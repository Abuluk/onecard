package com.onecard.account.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record BindCardDTO(
        @NotBlank @Size(max = 128) String operationId,
        @NotBlank @Size(max = 256) String reason) {
}
