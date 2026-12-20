package com.onecard.payment.vo;

import java.util.List;

public record RechargeOrderPageVO(List<RechargeOrderVO> items, int page, int size, long totalElements) {
    public RechargeOrderPageVO {
        items = List.copyOf(items);
    }
}
