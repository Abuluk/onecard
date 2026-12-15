package com.onecard.notification.vo;

import java.time.Instant;
import java.util.UUID;

public record NotificationDeadLetterVO(UUID notificationId, String eventId, String reasonCode, String reviewStatus,
        String reviewedBy, Instant reviewedAt, Instant updatedAt) {
}
