package com.onecard.payment.vo;

import java.util.List;

public record AdminRefundablePaymentPageVO(
        List<AdminRefundablePaymentVO> items,
        int page,
        int size,
        long totalElements) {

    public AdminRefundablePaymentPageVO {
        items = List.copyOf(items);
    }
}
