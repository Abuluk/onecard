package com.onecard.clearing.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ReconciliationDifferenceApprovalDTO(
        @NotNull Decision decision,
        @NotBlank @Size(max = 2000) String comment) {
    public enum Decision {
        APPROVE,
        REJECT
    }
}
