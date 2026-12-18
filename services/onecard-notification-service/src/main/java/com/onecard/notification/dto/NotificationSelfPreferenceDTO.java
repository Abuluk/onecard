package com.onecard.notification.dto;

import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.api.dto.NotificationEventType;
import jakarta.validation.constraints.NotNull;

public record NotificationSelfPreferenceDTO(
        @NotNull NotificationEventType eventType,
        @NotNull NotificationChannel channel,
        boolean enabled) {
}
