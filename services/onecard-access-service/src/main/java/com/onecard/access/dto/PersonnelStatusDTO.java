package com.onecard.access.dto;

import jakarta.validation.constraints.NotBlank;

public record PersonnelStatusDTO(@NotBlank String status) {
}
