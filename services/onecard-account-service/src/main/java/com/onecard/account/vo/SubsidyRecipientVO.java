package com.onecard.account.vo;

import java.time.Instant;
import java.util.UUID;

public record SubsidyRecipientVO(
        UUID accountId,
        String amount,
        String status,
        String operationId,
        UUID journalId,
        Instant updatedAt) {
}
