package com.onecard.transaction.vo;

import java.util.List;

public record VoucherApprovalPageVO(List<VoucherApprovalVO> items, int page, int size, long totalElements) {
    public VoucherApprovalPageVO {
        items = List.copyOf(items);
    }
}
