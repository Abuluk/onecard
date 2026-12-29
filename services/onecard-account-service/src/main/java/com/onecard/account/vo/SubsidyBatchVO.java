package com.onecard.account.vo;

import com.onecard.account.dto.SubsidyScopeType;
import java.time.Instant;
import java.util.UUID;

public record SubsidyBatchVO(
        UUID batchId,
        String name,
        String department,
        SubsidyScopeType scopeType,
        String scopeValue,
        String amountPerRecipient,
        int recipientCount,
        String totalAmount,
        int approvedCount,
        int issuedCount,
        String status,
        String createdBy,
        Instant createdAt,
        Instant updatedAt) {
}
