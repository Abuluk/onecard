package com.onecard.device.vo;

import java.util.UUID;

public record DeviceReservationReconciliationVO(UUID reservationId, String status, String remainingAmount) {
}
