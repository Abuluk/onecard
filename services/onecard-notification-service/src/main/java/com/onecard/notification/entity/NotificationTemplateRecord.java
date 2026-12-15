package com.onecard.notification.entity;

import com.onecard.notification.api.dto.NotificationChannel;
import java.time.Instant;
import java.util.Set;

public record NotificationTemplateRecord(String templateId, String templateCode, int templateVersion,
        NotificationChannel channel, String locale, String status, String body, Set<String> variables,
        String actorRef, Instant publishedAt, Instant updateTime) {
}
