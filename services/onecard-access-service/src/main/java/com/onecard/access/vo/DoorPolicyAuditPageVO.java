package com.onecard.access.vo;

import java.util.List;

public record DoorPolicyAuditPageVO(
        List<DoorPolicyAuditRecordVO> items,
        int page,
        int size,
        long totalElements) {

    public DoorPolicyAuditPageVO {
        items = List.copyOf(items);
    }
}
