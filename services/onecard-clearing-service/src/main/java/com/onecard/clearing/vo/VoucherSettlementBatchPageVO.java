package com.onecard.clearing.vo;

import java.util.List;

public record VoucherSettlementBatchPageVO(List<VoucherSettlementBatchVO> items, int page, int size,
        long totalElements) {
    public VoucherSettlementBatchPageVO {
        items = List.copyOf(items);
    }
}
