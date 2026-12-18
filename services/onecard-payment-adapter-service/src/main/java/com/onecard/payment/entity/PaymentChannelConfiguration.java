package com.onecard.payment.entity;

import com.onecard.payment.api.dto.PaymentEnvironment;
import com.onecard.payment.api.dto.PaymentProvider;
import com.onecard.payment.config.PaymentChannelProfile;
import java.time.Instant;

public record PaymentChannelConfiguration(
        String channelId,
        PaymentProvider provider,
        String product,
        PaymentEnvironment environment,
        String endpointRef,
        String merchantRef,
        String signingKeyRef,
        String platformCertificateRef,
        String callbackPath,
        String notifyUrl,
        String queryPolicy,
        String refundPolicy,
        String settlementRuleVersion,
        String approvedTestAmount,
        String callbackSecretRef,
        String signatureMode,
        boolean enabled,
        long revision,
        String createdBy,
        String updatedBy,
        Instant createTime,
        Instant updateTime) {

    public PaymentChannelProfile toProfile() {
        return new PaymentChannelProfile(channelId, provider, product, environment, endpointRef, merchantRef,
                signingKeyRef, platformCertificateRef, callbackPath, queryPolicy, refundPolicy,
                settlementRuleVersion, approvedTestAmount, callbackSecretRef, signatureMode, enabled, notifyUrl);
    }
}
