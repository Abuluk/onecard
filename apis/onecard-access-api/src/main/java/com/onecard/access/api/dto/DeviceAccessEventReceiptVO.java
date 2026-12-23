package com.onecard.access.api.dto;

import java.util.UUID;

public record DeviceAccessEventReceiptVO(UUID messageId, String status) {
}
