package com.onecard.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record HandleSelfServiceRequestDTO(
        @NotNull UUID operationId, @NotNull Action action,
        @NotBlank @Size(max = 256) String note,
        @Size(max = 64) String issuer, @Size(min = 16, max = 255) String opaqueToken) {
    public enum Action { VERIFY_AT_COUNTER, RECORD_VERIFICATION, REJECT, ISSUE_PICKUP_CARD }
}
