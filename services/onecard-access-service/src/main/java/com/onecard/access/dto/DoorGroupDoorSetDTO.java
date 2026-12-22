package com.onecard.access.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record DoorGroupDoorSetDTO(
        @NotNull @Size(min = 1, max = 1000) List<@NotEmpty @Size(max = 128) String> doorIds) {
}
