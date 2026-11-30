package com.onecard.device.service;

import com.onecard.device.vo.DeviceOutboxReplayVO;

public record DeviceOutboxReplayOutcome(DeviceOutboxReplayVO replay, boolean accepted) {
}
