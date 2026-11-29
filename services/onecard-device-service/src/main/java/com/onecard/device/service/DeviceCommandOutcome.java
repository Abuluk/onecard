package com.onecard.device.service;

import com.onecard.device.vo.DeviceCommandManagementVO;

public record DeviceCommandOutcome(DeviceCommandManagementVO command, boolean created) {
}
