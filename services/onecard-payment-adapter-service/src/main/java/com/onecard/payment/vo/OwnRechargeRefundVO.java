package com.onecard.payment.vo;

import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentRefundStatus;
import java.time.Instant;
import java.util.UUID;

public record OwnRechargeRefundVO(UUID refundId, UUID paymentId, String merchantOrderNo, String channelId,
        String amount, String currency, PaymentRefundStatus refundStatus, PaymentAccountStatus accountStatus,
        Instant createdAt, Instant updatedAt) { }
