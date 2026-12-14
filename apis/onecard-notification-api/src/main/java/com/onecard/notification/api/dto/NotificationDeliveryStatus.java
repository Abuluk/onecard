package com.onecard.notification.api.dto;

public enum NotificationDeliveryStatus {
    RECEIVED,
    SUPPRESSED,
    PENDING,
    SENDING,
    SENT,
    RETRY_WAITING,
    RATE_LIMITED,
    FAILED,
    MANUAL_REVIEW,
    EXPIRED
}
