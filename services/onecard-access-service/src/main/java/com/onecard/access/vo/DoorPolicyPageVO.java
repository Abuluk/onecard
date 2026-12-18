package com.onecard.access.vo;

import java.util.List;

public record DoorPolicyPageVO(List<DoorPolicyVO> items, int page, int size, long totalElements) {
    public DoorPolicyPageVO {
        items = List.copyOf(items);
    }
}
