package com.onecard.payment.vo;

import java.util.List;

public record PaymentAdminAuditPageVO(List<PaymentAdminAuditRecordVO> items, int page, int size, long totalElements) {
    public PaymentAdminAuditPageVO {
        items = List.copyOf(items);
    }
}
