package com.onecard.payment.vo;

public record RechargeOptionVO(
        String channelId,
        String provider,
        String environment) {
}
