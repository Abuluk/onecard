package com.onecard.device.api.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

public record DeviceEventDTO(
        @NotBlank @Size(max = 64) String tenantId,
        @NotBlank @Size(max = 128) String terminalId,
        @NotNull UUID messageId,
        @Min(1) int schemaVersion,
        @Min(1) long localSeqNo,
        @NotBlank @Pattern(regexp = "^[a-f0-9]{64}$") String payloadDigest,
        @NotNull Instant issuedAt,
        @NotNull Instant occurredAt,
        @NotNull DeviceEventType eventType,
        @NotNull JsonNode payload) {
}
