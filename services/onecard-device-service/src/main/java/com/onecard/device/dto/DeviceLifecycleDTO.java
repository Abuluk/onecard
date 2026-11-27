package com.onecard.device.dto;

import jakarta.validation.constraints.NotNull;

public record DeviceLifecycleDTO(@NotNull DeviceManagementReasonCode reasonCode) {
}
