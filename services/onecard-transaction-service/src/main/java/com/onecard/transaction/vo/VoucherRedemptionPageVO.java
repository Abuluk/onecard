package com.onecard.transaction.vo;

import java.util.List;

public record VoucherRedemptionPageVO(List<VoucherRedemptionVO> items, int page, int size, long totalElements) {
    public VoucherRedemptionPageVO {
        items = List.copyOf(items);
    }
}
