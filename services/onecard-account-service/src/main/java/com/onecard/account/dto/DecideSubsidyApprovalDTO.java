package com.onecard.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record DecideSubsidyApprovalDTO(
        @NotNull UUID operationId,
        @NotNull Decision decision,
        @NotBlank @Size(max = 2000) String comment) {

    public enum Decision {
        APPROVE,
        REJECT
    }
}
