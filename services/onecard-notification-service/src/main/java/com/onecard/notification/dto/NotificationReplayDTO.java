package com.onecard.notification.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record NotificationReplayDTO(
        @NotBlank @Size(max = 128) String idempotencyKey,
        @NotBlank @Size(max = 128) String actorRef) {
}
