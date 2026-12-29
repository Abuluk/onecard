package com.onecard.clearing.vo;

import java.util.List;

public record ClearingMerchantPageVO(List<ClearingMerchantVO> items, int page, int size, long totalElements) {
    public ClearingMerchantPageVO {
        items = List.copyOf(items);
    }
}
