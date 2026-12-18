package com.onecard.transaction.vo;

import java.util.List;

public record AdminTransactionPageVO(List<AdminTransactionVO> items, int page, int size, long totalElements) {
    public AdminTransactionPageVO {
        items = List.copyOf(items);
    }
}
