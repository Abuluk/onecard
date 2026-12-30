package com.onecard.account.vo;

import java.util.List;

public record AdminSelfServiceRequestPageVO(List<AdminSelfServiceRequestVO> items, int page, int size,
        long totalElements) {
    public AdminSelfServiceRequestPageVO {
        items = List.copyOf(items);
    }
}
