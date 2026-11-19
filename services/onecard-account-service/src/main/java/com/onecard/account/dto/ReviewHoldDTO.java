package com.onecard.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ReviewHoldDTO(@NotBlank @Size(max = 128) String operationId,
        @NotBlank @Size(max = 128) String holdOperationId, @NotNull Decision decision,
        @NotBlank @Size(max = 256) String reason) {
    public enum Decision { APPROVE, REJECT }
}
