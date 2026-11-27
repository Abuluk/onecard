package com.onecard.device.vo;

import java.util.List;

public record DeviceCommandBatchVO(List<DeviceCommandVO> commands, long nextCommandVersion, boolean hasMore) {
}
