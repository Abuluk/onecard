package com.onecard.notification.entity;

public record NotificationInboxRecord(String eventId, String payloadDigest, String eventType, String tenantId,
        String aggregateType, String aggregateId, long aggregateVersion, String templateCode, String channels,
        String processingStatus) {
}
