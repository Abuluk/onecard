package com.onecard.account.api.dto;

import java.time.Instant;
import java.util.UUID;

public record ReservationVO(
        UUID reservationId,
        UUID accountId,
        UUID cardId,
        String deviceId,
        String amount,
        String remainingAmount,
        CurrencyCode currency,
        long tokenVersion,
        Instant expiresAt,
        ReservationStatus status) {
}
