package com.onecard.access.vo;

import java.util.List;

public record DoorAssetPageVO(List<DoorAssetVO> items, int page, int size, long totalElements) {
    public DoorAssetPageVO {
        items = List.copyOf(items);
    }
}
