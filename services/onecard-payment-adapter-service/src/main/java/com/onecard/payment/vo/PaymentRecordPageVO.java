package com.onecard.payment.vo;

import java.util.List;

public record PaymentRecordPageVO<T>(List<T> items, int page, int size, long totalElements) {
    public PaymentRecordPageVO {
        items = List.copyOf(items);
    }
}
