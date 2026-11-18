package com.onecard.account.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterCardDTO(
        @NotBlank @Size(max = 128) String operationId,
        @NotBlank @Size(max = 64) String issuer,
        @NotBlank @Size(min = 16, max = 255) String cardToken) {

    @Override
    public String toString() {
        return "RegisterCardDTO[operationId=" + operationId + ", issuer=" + issuer + ", cardToken=[REDACTED]]";
    }
}
