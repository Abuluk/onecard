package com.onecard.payment.vo;

import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentPlatformStatus;
import java.time.Instant;
import java.util.UUID;

public record AdminRechargeOrderVO(UUID paymentId, UUID accountId, String merchantOrderNo,
        String channelId, String amount, String currency, PaymentPlatformStatus platformStatus,
        PaymentAccountStatus accountStatus, Instant createdAt) { }
