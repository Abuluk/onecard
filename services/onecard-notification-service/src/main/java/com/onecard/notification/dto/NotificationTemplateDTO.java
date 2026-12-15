package com.onecard.notification.dto;

import com.onecard.notification.api.dto.NotificationChannel;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Set;

public record NotificationTemplateDTO(
        @NotBlank @Size(max = 128) @Pattern(regexp = "^[a-zA-Z0-9._-]+$") String templateCode,
        @NotNull Integer templateVersion,
        @NotNull NotificationChannel channel,
        @NotBlank @Size(max = 32) String locale,
        @NotBlank @Size(max = 4000) String body,
        @NotEmpty @Size(max = 32) Set<@Pattern(regexp = "^[a-zA-Z][a-zA-Z0-9_]{0,63}$") String> variables,
        @Size(max = 128) String actorRef) {
}
