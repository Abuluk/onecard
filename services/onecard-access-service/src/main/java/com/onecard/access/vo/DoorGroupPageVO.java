package com.onecard.access.vo;

import java.util.List;

public record DoorGroupPageVO(List<DoorGroupVO> items, int page, int size, long totalElements) {
    public DoorGroupPageVO {
        items = List.copyOf(items);
    }
}
