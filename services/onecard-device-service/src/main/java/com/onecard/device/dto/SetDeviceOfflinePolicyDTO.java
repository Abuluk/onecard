package com.onecard.device.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

public record SetDeviceOfflinePolicyDTO(
        @NotNull UUID accountId,
        @NotNull UUID reservationId,
        @Min(1) long policyVersion,
        @NotBlank @Pattern(regexp = "^(?!0+\\.00$)\\d{1,17}\\.\\d{2}$") String maxTransactionAmount,
        @NotNull JsonNode freezeEntries) {
}
