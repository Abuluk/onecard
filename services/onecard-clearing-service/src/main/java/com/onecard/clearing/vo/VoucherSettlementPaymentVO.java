package com.onecard.clearing.vo;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record VoucherSettlementPaymentVO(UUID paymentId, String operationId, UUID batchId, UUID originItemId,
        BigDecimal amount, String paymentReference, String paidBy, Instant paidAt, String comment) {
}
