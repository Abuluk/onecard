package com.onecard.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CompensateHoldDTO(@NotBlank @Size(max = 128) String operationId,
        @NotBlank @Size(max = 128) String holdOperationId, @NotNull EvidenceOutcome outcome,
        @NotBlank @Size(max = 128) String evidenceRef,
        @NotBlank @Pattern(regexp = "[a-f0-9]{64}") String evidenceSha256,
        @NotBlank @Size(max = 256) String reason) {
    public enum EvidenceOutcome { NO_EXTERNAL_EFFECT_CONFIRMED }
}
