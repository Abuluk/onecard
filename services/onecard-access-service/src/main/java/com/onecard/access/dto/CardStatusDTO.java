package com.onecard.access.dto;

import jakarta.validation.constraints.NotBlank;

public record CardStatusDTO(@NotBlank String status) {
}
