package com.onecard.account.vo;

import java.util.List;

public record AdminAuditPageVO(List<AdminAuditRecordVO> items, int page, int size, long totalElements) {
    public AdminAuditPageVO {
        items = List.copyOf(items);
    }
}
