package com.onecard.notification.entity;

public record NotificationAggregateCheckpoint(long latestVersion, String latestEventId) {
}
