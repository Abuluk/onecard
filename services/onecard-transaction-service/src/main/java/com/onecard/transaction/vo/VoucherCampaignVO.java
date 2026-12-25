package com.onecard.transaction.vo;

public record VoucherCampaignVO(
        String id,
        String name,
        String type,
        String faceValue,
        String audience,
        String scene,
        int claimed,
        int quota,
        int redeemed,
        String expires,
        String status) {
}
