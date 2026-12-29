package com.onecard.clearing.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record ChangeClearingMerchantStatusDTO(
        @NotNull UUID operationId,
        @NotBlank @Pattern(regexp = "ACTIVE|PAUSED") String status,
        @NotBlank @Size(max = 512) String reason) {
}
