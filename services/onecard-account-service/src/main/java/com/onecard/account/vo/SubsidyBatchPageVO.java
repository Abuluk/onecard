package com.onecard.account.vo;

import java.util.List;

public record SubsidyBatchPageVO(List<SubsidyBatchVO> items, int page, int size, long totalElements) {
    public SubsidyBatchPageVO {
        items = List.copyOf(items);
    }
}
