package com.onecard.device.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import tools.jackson.databind.JsonNode;

import java.time.Instant;

public record CreateDeviceCommandDTO(
        @NotBlank @Pattern(regexp = "^[A-Z][A-Z0-9_.-]{0,63}$") String commandType,
        @PositiveOrZero Long expectedShadowVersion,
        @NotNull Instant expiresAt,
        @NotNull JsonNode payload) {
}
