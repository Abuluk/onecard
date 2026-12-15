package com.onecard.notification.vo;

import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.api.dto.NotificationEventType;

public record NotificationPreferenceVO(String tenantId, String recipientRef, NotificationEventType eventType,
        NotificationChannel channel, boolean enabled, String actorRef) {
}
