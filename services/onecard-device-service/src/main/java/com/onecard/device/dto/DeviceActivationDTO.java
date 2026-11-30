package com.onecard.device.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record DeviceActivationDTO(@NotNull UUID messageId, @Min(1) long localSeqNo) {
}
