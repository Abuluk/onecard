package com.onecard.notification.vo;

import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.api.dto.NotificationDeliveryStatus;
import com.onecard.notification.api.dto.NotificationEventType;
import java.time.Instant;
import java.util.UUID;

public record NotificationResultVO(
        UUID notificationId,
        String eventId,
        String aggregateId,
        NotificationEventType eventType,
        NotificationDeliveryStatus status,
        NotificationChannel channel,
        String providerOutcome,
        String failureCode,
        Instant updatedAt) {
}
