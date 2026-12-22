package com.onecard.device.vo;

import java.util.List;

public record DeviceRegistryPageVO(List<DeviceManagementVO> items, int page, int size, long totalElements) {
    public DeviceRegistryPageVO {
        items = List.copyOf(items);
    }
}
