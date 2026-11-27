package com.onecard.device.api.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

public record DeviceCommandAckDTO(
        @NotNull UUID commandId,
        @NotBlank @Size(max = 64) String tenantId,
        @NotBlank @Size(max = 128) String terminalId,
        @Min(1) long commandVersion,
        @NotNull DeviceCommandAckResult result,
        @NotBlank @Pattern(regexp = "^[a-f0-9]{64}$") String resultDigest,
        @NotNull JsonNode resultPayload,
        @NotNull Instant deviceReportedAt) {
}
