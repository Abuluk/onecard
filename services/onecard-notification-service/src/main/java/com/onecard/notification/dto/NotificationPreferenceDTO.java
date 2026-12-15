package com.onecard.notification.dto;

import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.api.dto.NotificationEventType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record NotificationPreferenceDTO(
        @NotBlank @Size(max = 64) String tenantId,
        @NotBlank @Size(max = 128) String recipientRef,
        @NotNull NotificationEventType eventType,
        @NotNull NotificationChannel channel,
        boolean enabled,
        @Size(max = 128) String actorRef) {
}
