package com.onecard.account.vo;

import java.util.List;
import java.util.UUID;

public record AccountClosurePreviewVO(String currency, String bookBalance, String reservedBalance,
        String traceableRecharge, String subsidyBalance, String manualReview, String unclassifiedBalance, String crossOrderRefund,
        boolean traceComplete, List<RechargeSource> rechargeSources) {
    public record RechargeSource(UUID paymentId, String originalAmount, String spentAmount, String refundFundingAmount,
            String remainingAmount) { }
}
