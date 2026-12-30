package com.onecard.payment.vo;

import java.util.UUID;

public record AdminClosureRefundQuoteVO(UUID paymentId, String merchantOrderNo, String channelId, String originalAmount,
        String unusedAmount, String channelRemainingAmount, String refundableAmount, String currency,
        String unavailableReason) { }
