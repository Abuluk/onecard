package com.onecard.device.service;

import com.onecard.device.vo.DeviceCommandAckVO;

public record DeviceCommandAckOutcome(DeviceCommandAckVO acknowledgement, boolean recorded) {
}
