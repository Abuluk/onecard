package com.onecard.account.vo;

import com.onecard.account.api.dto.ReservationVO;

import java.time.Instant;
import java.util.UUID;

public record AdminReservationVO(
        UUID reservationId,
        UUID accountId,
        UUID cardId,
        String terminalId,
        String amount,
        String remainingAmount,
        String status,
        long tokenVersion,
        Instant expiresAt) {

    public static AdminReservationVO from(ReservationVO reservation) {
        return new AdminReservationVO(reservation.reservationId(), reservation.accountId(), reservation.cardId(),
                reservation.deviceId(), reservation.amount(), reservation.remainingAmount(),
                reservation.status().name(), reservation.tokenVersion(), reservation.expiresAt());
    }
}
