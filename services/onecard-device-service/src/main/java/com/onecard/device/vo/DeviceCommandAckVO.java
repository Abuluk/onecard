package com.onecard.device.vo;

import com.onecard.device.api.dto.DeviceCommandStatus;

import java.time.Instant;
import java.util.UUID;

public record DeviceCommandAckVO(UUID commandId, DeviceCommandStatus status, Instant receivedAt) {
}
