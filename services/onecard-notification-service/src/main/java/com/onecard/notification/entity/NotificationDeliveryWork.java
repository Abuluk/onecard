package com.onecard.notification.entity;

import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.api.dto.NotificationEventType;
import java.time.Instant;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

public record NotificationDeliveryWork(UUID notificationId, String eventId, String tenantId, String recipientRef,
        NotificationEventType eventType, NotificationChannel channel, String templateCode, int templateVersion,
        long aggregateVersion, String aggregateType, String aggregateId, JsonNode payload, int attemptCount,
        Instant leaseUntil) {
}
