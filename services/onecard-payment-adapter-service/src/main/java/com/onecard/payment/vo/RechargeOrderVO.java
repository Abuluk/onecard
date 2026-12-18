package com.onecard.payment.vo;

import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentChannelStatus;
import com.onecard.payment.api.dto.PaymentPlatformStatus;
import java.time.Instant;
import java.util.UUID;

public record RechargeOrderVO(
        UUID orderId,
        String operationId,
        String amount,
        String currency,
        String channelId,
        PaymentPlatformStatus status,
        PaymentChannelStatus channelStatus,
        PaymentAccountStatus accountStatus,
        String paymentPayload,
        Instant expiresAt,
        Instant updatedAt) {
}
