package com.onecard.device.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record DeviceCommandQuery(@Min(0) long afterVersion, @Min(1) @Max(100) int limit) {
}
