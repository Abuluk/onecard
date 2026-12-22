package com.onecard.access.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public record DoorGroupQuery(
        @Size(max = 128) String search,
        Boolean active,
        @Min(0) int page,
        @Min(1) @Max(100) int size) {
}
