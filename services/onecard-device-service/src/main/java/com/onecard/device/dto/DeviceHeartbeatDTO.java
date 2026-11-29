package com.onecard.device.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record DeviceHeartbeatDTO(
        @NotNull UUID messageId,
        @Min(1) int schemaVersion,
        @Min(1) long localSeqNo,
        @NotBlank @Size(max = 32) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:+-]*$") String protocolVersion,
        @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._+-]*$") String firmwareVersion) {
}
