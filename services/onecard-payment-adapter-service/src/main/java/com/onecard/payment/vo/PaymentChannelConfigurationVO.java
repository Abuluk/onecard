package com.onecard.payment.vo;

import com.onecard.payment.api.dto.PaymentEnvironment;
import com.onecard.payment.api.dto.PaymentProvider;
import java.time.Instant;

public record PaymentChannelConfigurationVO(
        String channelId,
        PaymentProvider provider,
        String product,
        PaymentEnvironment environment,
        String endpointRef,
        String merchantRef,
        String callbackPath,
        String notifyUrl,
        String queryPolicy,
        String refundPolicy,
        String settlementRuleVersion,
        String approvedTestAmount,
        boolean enabled,
        boolean adapterAvailable,
        boolean credentialsConfigured,
        long revision,
        String createdBy,
        String updatedBy,
        Instant createTime,
        Instant updateTime) {
}
