package com.onecard.account.service;

import java.time.Instant;

public record AccountOutboxEvent(
        String eventId,
        String operationId,
        String eventType,
        int schemaVersion,
        String aggregateType,
        String aggregateId,
        String payload,
        Instant occurredAt) {
}
