package com.onecard.device.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

import tools.jackson.databind.JsonNode;

public record DeviceShadowReportDTO(
        @NotNull UUID messageId,
        @Min(1) int schemaVersion,
        @Min(1) long localSeqNo,
        @Min(1) long reportedVersion,
        @NotNull JsonNode reportedState) {
}
