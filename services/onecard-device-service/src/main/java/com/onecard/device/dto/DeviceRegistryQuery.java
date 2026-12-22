package com.onecard.device.dto;

import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.api.dto.DeviceType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public record DeviceRegistryQuery(
        @Size(max = 128) String search,
        DeviceType deviceType,
        DeviceStatus status,
        @Min(0) int page,
        @Min(1) @Max(100) int size) {
}
