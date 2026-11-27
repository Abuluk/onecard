package com.onecard.device.dto;

import com.onecard.device.api.dto.DeviceEventType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

public record SubmitDeviceEventDTO(
        @NotNull UUID messageId,
        @Min(1) int schemaVersion,
        @Min(1) long localSeqNo,
        @NotBlank @Pattern(regexp = "^[a-f0-9]{64}$") String payloadDigest,
        @NotNull Instant issuedAt,
        @NotNull Instant occurredAt,
        @NotNull DeviceEventType eventType,
        @NotNull JsonNode payload) {
}
