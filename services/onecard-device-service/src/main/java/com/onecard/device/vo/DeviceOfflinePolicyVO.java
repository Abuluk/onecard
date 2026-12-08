package com.onecard.device.vo;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

public record DeviceOfflinePolicyVO(
        long policyVersion,
        UUID accountId,
        UUID cardId,
        UUID reservationId,
        long tokenVersion,
        String poolLimitMinor,
        String remainingMinor,
        String maxTransactionMinor,
        Instant expiresAt,
        JsonNode freezeEntries) {
}
