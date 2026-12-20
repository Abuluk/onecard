package com.onecard.device.vo;

import com.onecard.account.api.dto.ReservationStatus;

import java.util.UUID;

public record DeviceOfflinePolicyConfigurationVO(
        UUID accountId,
        UUID cardId,
        UUID reservationId,
        long policyVersion,
        ReservationStatus reservationStatus,
        String remainingAmount) {
}
