package com.onecard.access.vo;

import java.time.Instant;

public record AccessCardVO(
        String cardId,
        String personId,
        String maskedNumber,
        String issuer,
        String status,
        Instant validFrom,
        Instant validUntil) {
}
