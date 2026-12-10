package com.onecard.access.vo;

import java.util.List;

public record AccessSecurityAuditPageVO(long total, int page, int size, List<AccessSecurityAuditEventVO> events) {

    public AccessSecurityAuditPageVO {
        events = List.copyOf(events);
    }
}
