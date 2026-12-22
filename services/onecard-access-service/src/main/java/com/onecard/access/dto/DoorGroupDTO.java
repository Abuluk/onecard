package com.onecard.access.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DoorGroupDTO(
        @NotBlank @Size(max = 128) String name,
        @NotBlank @Size(max = 128) String building,
        @NotBlank @Size(max = 128) String policyRef,
        @NotBlank @Size(max = 64) String accessHours) {
}
