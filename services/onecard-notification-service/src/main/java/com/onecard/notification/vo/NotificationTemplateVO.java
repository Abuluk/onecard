package com.onecard.notification.vo;

import com.onecard.notification.api.dto.NotificationChannel;
import java.time.Instant;
import java.util.Set;

public record NotificationTemplateVO(String templateId, String templateCode, int templateVersion,
        NotificationChannel channel, String locale, String status, Set<String> variables, String actorRef,
        Instant publishedAt, Instant updatedAt) {
}
