package com.onecard.payment.vo;

import java.util.List;

public record AdminPaymentRefundPageVO(List<AdminPaymentRefundVO> items, int page, int size, long totalElements) {
    public AdminPaymentRefundPageVO {
        items = List.copyOf(items);
    }
}
