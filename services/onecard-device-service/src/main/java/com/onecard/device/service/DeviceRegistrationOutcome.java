package com.onecard.device.service;

import com.onecard.device.vo.DeviceManagementVO;

public record DeviceRegistrationOutcome(DeviceManagementVO device, boolean created) {
}
