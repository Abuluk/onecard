package com.onecard.device.api.dto;

public enum DeviceCommandStatus {
    PENDING,
    DISPATCHING,
    DELIVERED,
    AWAITING_ACK,
    ACKNOWLEDGED,
    RETRY_WAIT,
    CANCELLED,
    EXPIRED,
    FAILED,
    DEAD_LETTERED
}
