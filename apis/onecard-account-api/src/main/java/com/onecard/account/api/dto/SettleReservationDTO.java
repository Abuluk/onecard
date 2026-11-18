package com.onecard.account.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record SettleReservationDTO(
        @NotBlank @Size(max = 128) String operationId,
        @NotBlank @Size(max = 128) String sourceRef,
        @NotNull ReservationDecision decision,
        @NotBlank @Pattern(regexp = "^(?!0+\\.00$)\\d{1,17}\\.\\d{2}$") String amount,
        @Size(max = 256) String reason) {
}
