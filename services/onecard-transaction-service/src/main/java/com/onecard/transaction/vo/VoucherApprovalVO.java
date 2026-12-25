package com.onecard.transaction.vo;

public record VoucherApprovalVO(
        String id,
        String department,
        String applicant,
        String packageName,
        String type,
        int quantity,
        String amount,
        String submittedAt,
        String status) {
}
