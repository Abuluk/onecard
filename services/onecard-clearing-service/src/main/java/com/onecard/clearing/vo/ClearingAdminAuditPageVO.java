package com.onecard.clearing.vo;

import java.util.List;

public record ClearingAdminAuditPageVO(List<ClearingAdminAuditRecordVO> items, int page, int size, long totalElements) {
    public ClearingAdminAuditPageVO {
        items = List.copyOf(items);
    }
}
