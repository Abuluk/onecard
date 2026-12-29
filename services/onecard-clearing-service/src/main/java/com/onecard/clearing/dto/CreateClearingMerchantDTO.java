package com.onecard.clearing.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record CreateClearingMerchantDTO(
        @NotNull UUID operationId,
        @NotBlank @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._-]*$") @Size(max = 64) String merchantId,
        @NotBlank @Size(max = 128) String name,
        @NotBlank @Size(max = 64) String category,
        @NotBlank @Size(max = 128) String area,
        @NotBlank @Size(max = 64) String tenantId,
        @NotBlank @Size(max = 128) String terminalId,
        @NotBlank @Size(max = 128) String windowName) {
}
