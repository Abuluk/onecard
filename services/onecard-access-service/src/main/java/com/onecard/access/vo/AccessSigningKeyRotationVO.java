package com.onecard.access.vo;

import com.onecard.access.entity.AccessSigningKeyRotation;

import java.time.Instant;
import java.util.UUID;

public record AccessSigningKeyRotationVO(
        UUID rotationId,
        String previousKeyId,
        String replacementKeyId,
        AccessSigningKeyRotation.Status status,
        int targetCount,
        int acknowledgedCount,
        Instant timeoutAt,
        Instant retireAt,
        String failureCode,
        Instant createdAt,
        Instant updatedAt) {
}
