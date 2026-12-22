package com.onecard.access.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record DoorGroupDoorSetDTO(
        @NotNull @Size(max = 1000) List<@jakarta.validation.constraints.NotBlank @Size(max = 128) String> doorIds) {
}
