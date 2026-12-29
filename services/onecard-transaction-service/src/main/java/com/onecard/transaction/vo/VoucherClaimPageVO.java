package com.onecard.transaction.vo;

import java.util.List;

public record VoucherClaimPageVO(List<VoucherClaimVO> items, int page, int size, long totalElements) {
    public VoucherClaimPageVO {
        items = List.copyOf(items);
    }
}
