package com.onecard.payment.vo;

public record AdminPaymentSummaryVO(
        long todaySucceededPayments,
        String todaySucceededAmount,
        long refundsAwaitingConvergence) {
}
