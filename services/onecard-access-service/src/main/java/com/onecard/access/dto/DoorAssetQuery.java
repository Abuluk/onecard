package com.onecard.access.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public record DoorAssetQuery(
        @Size(max = 128) String search,
        DoorAssetStatus status,
        @Size(max = 128) String deviceId,
        @Min(0) int page,
        @Min(1) @Max(100) int size) {
}
