package com.onecard.device.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import tools.jackson.databind.JsonNode;

public record SetDeviceShadowDTO(
        @NotNull @PositiveOrZero Long expectedVersion,
        @NotNull JsonNode desiredState) {
}
