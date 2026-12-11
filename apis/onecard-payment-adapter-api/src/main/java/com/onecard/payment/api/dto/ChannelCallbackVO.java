package com.onecard.payment.api.dto;

import java.time.Instant;
import java.util.UUID;

public record ChannelCallbackVO(
        UUID callbackId,
        String eventId,
        String channelId,
        PaymentCallbackEventType eventType,
        String processingStatus,
        UUID paymentId,
        UUID refundId,
        Instant receivedAt) {
}
