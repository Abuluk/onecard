package com.onecard.device.api.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

public record DeviceCommandDTO(
        @NotNull UUID commandId,
        @NotBlank @Size(max = 64) String tenantId,
        @NotBlank @Size(max = 128) String terminalId,
        @NotBlank @Pattern(regexp = "^[A-Z][A-Z0-9_.-]{0,63}$") String commandType,
        @Min(1) long commandVersion,
        @Min(0) Long expectedShadowVersion,
        @NotNull Instant expiresAt,
        @NotBlank @Pattern(regexp = "^[a-f0-9]{64}$") String payloadDigest,
        @NotNull JsonNode payload) {
}
