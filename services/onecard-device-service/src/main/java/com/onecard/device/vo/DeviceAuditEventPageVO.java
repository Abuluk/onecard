package com.onecard.device.vo;

import java.util.List;

public record DeviceAuditEventPageVO(
        List<DeviceAuditEventVO> items,
        int page,
        int size,
        long total) {
}
