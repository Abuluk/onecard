package com.onecard.clearing.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ReconciliationDifferenceReviewDTO(
        @NotNull Disposition disposition,
        @NotBlank @Size(max = 2000) String comment) {
    public enum Disposition {
        ACCEPT_DIFFERENCE,
        FOLLOW_UP
    }
}
