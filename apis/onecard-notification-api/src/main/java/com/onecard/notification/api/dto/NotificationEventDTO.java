package com.onecard.notification.api.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * Versioned event envelope consumed by the notification service.
 *
 * <p>The recipient reference and payload are opaque to producers. They must
 * contain only the minimum display data approved by the event contract.</p>
 */
public record NotificationEventDTO(
        @NotBlank @Size(max = 128) String eventId,
        @Min(1) int schemaVersion,
        @NotNull NotificationEventType eventType,
        @NotBlank @Size(max = 64) String tenantId,
        @NotBlank @Size(max = 64) String aggregateType,
        @NotBlank @Size(max = 128) String aggregateId,
        @Min(1) long aggregateVersion,
        @NotNull Instant occurredAt,
        @Size(max = 128) String traceId,
        @NotBlank @Size(max = 128) String recipientRef,
        @NotBlank @Size(max = 128) String templateCode,
        @NotEmpty @Size(max = 3) List<NotificationChannel> channels,
        @NotNull JsonNode payload,
        @NotBlank @Pattern(regexp = "^[a-f0-9]{64}$") String payloadDigest) {
}
