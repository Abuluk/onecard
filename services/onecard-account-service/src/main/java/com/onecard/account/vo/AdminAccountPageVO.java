package com.onecard.account.vo;

import java.util.List;

public record AdminAccountPageVO(List<AdminAccountVO> items, int page, int size, long totalElements) {
    public AdminAccountPageVO {
        items = List.copyOf(items);
    }
}
