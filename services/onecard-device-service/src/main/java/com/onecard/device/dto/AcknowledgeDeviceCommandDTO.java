package com.onecard.device.dto;

import com.onecard.device.api.dto.DeviceCommandAckResult;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

public record AcknowledgeDeviceCommandDTO(
        @Min(1) long commandVersion,
        @NotNull DeviceCommandAckResult result,
        @NotNull @Pattern(regexp = "^[a-f0-9]{64}$") String resultDigest,
        @NotNull JsonNode resultPayload,
        @NotNull Instant deviceReportedAt) {
}
