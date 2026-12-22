package com.onecard.access.vo;

import java.util.List;

public record AccessPersonPageVO(List<AccessPersonVO> items, int page, int size, long totalElements) {
    public AccessPersonPageVO {
        items = List.copyOf(items);
    }
}
