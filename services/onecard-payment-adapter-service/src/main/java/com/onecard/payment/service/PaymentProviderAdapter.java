package com.onecard.payment.service;

import com.onecard.payment.config.PaymentChannelProfile;
import com.onecard.payment.api.dto.PaymentChannelStatus;
import com.onecard.payment.api.dto.PaymentPlatformStatus;
import com.onecard.payment.api.dto.PaymentProviderOutcome;
import com.onecard.payment.entity.PaymentIntent;
import com.onecard.payment.entity.PaymentRefund;

public interface PaymentProviderAdapter {
    boolean supports(PaymentChannelProfile profile);

    ProviderPaymentResult create(PaymentChannelProfile profile, PaymentIntent payment, String paymentAuthCode);

    ProviderPaymentResult query(PaymentChannelProfile profile, PaymentIntent payment);

    ProviderPaymentResult close(PaymentChannelProfile profile, PaymentIntent payment);

    ProviderPaymentResult refund(PaymentChannelProfile profile, PaymentIntent payment, String refundRequestNo,
            java.math.BigDecimal amount);

    ProviderPaymentResult queryRefund(PaymentChannelProfile profile, PaymentIntent payment, PaymentRefund refund);

    record ProviderPaymentResult(String channelOrderNo, String providerCode, PaymentProviderOutcome outcome,
            String responseDigest, String paymentPayload) {
        public ProviderPaymentResult(String channelOrderNo, String providerCode, PaymentProviderOutcome outcome,
                String responseDigest) {
            this(channelOrderNo, providerCode, outcome, responseDigest, null);
        }

        public ProviderPaymentResult {
            if (outcome == null) throw new IllegalArgumentException("Provider outcome is required");
        }

        public PaymentPlatformStatus platformStatus() {
            return switch (outcome) {
                case PENDING -> PaymentPlatformStatus.PENDING;
                case SUCCEEDED -> PaymentPlatformStatus.SUCCEEDED;
                case FAILED -> PaymentPlatformStatus.FAILED;
                case UNKNOWN -> PaymentPlatformStatus.UNKNOWN;
                case CLOSED -> PaymentPlatformStatus.CLOSED;
            };
        }

        public PaymentChannelStatus channelStatus() {
            return switch (outcome) {
                case PENDING -> PaymentChannelStatus.ACCEPTED;
                case SUCCEEDED -> PaymentChannelStatus.SUCCEEDED;
                case FAILED -> PaymentChannelStatus.FAILED;
                case UNKNOWN -> PaymentChannelStatus.UNKNOWN;
                case CLOSED -> PaymentChannelStatus.CLOSED;
            };
        }
    }
}
