package com.onecard.clearing.vo;

import java.util.List;

public record VoucherSettlementItemPageVO(List<VoucherSettlementItemVO> items, int page, int size,
        long totalElements) {
    public VoucherSettlementItemPageVO {
        items = List.copyOf(items);
    }
}
