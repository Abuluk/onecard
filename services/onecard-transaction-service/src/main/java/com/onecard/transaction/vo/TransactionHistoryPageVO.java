package com.onecard.transaction.vo;

import java.util.List;

public record TransactionHistoryPageVO(
        List<TransactionHistoryItemVO> items,
        int page,
        int size,
        long totalElements) {
}
