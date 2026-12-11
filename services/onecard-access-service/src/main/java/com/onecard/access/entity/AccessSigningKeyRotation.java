package com.onecard.access.entity;

import java.time.Instant;
import java.util.UUID;

public record AccessSigningKeyRotation(
        UUID rotationId,
        String tenantId,
        String idempotencyKey,
        String previousKeyId,
        String replacementKeyId,
        String replacementPublicKeyX509Base64,
        Status status,
        String createdBy,
        Instant timeoutAt,
        Instant retireAt,
        String failureCode,
        Instant createdAt,
        Instant updatedAt) {

    public enum Status {
        PREPARING,
        PROMOTING,
        RETIRING,
        ABORTING,
        COMPLETED,
        ABORTED
    }
}
