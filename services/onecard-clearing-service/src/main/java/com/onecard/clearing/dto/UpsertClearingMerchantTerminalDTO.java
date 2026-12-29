package com.onecard.clearing.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record UpsertClearingMerchantTerminalDTO(
        @NotNull UUID operationId,
        @NotBlank @Size(max = 64) String tenantId,
        @NotBlank @Size(max = 128) String terminalId,
        @NotBlank @Size(max = 128) String windowName,
        @NotBlank @Size(max = 512) String reason) {
}
