package com.onecard.device.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.UUID;

public record DeviceReservationReconciliationDTO(
        @NotNull UUID cardId,
        @NotNull UUID reservationId,
        @NotNull UUID messageId,
        @Positive long localSeqNo) {
}
