package com.onecard.device.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record PollDeviceCommandsDTO(
        @NotNull @Min(0) Long afterVersion,
        @NotNull @Min(1) @Max(100) Integer limit) {
}
