package com.onecard.access.entity;

import java.util.UUID;

public record AccessSigningKeyRotationTarget(
        String tenantId,
        UUID rotationId,
        String deviceId,
        Status status,
        UUID commandId,
        int deliveryAttempts,
        String lastErrorCode) {

    public enum Status {
        PREPARE_PENDING,
        PREPARE_SUBMITTED,
        PREPARED,
        PROMOTE_PENDING,
        PROMOTE_SUBMITTED,
        PROMOTED,
        RETIRE_PENDING,
        RETIRE_SUBMITTED,
        RETIRED,
        CANCEL_PENDING,
        CANCEL_SUBMITTED,
        CANCELLED
    }
}
