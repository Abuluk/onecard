package com.onecard.device.dto;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record RotateDeviceCertificateDTO(
        @NotBlank @Pattern(regexp = "(?i)^[0-9a-f]{64}$") String certificateFingerprint,
        @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9:-]+$") String certificateSerialNumber,
        @NotNull @Future Instant certificateNotAfter,
        @NotNull DeviceManagementReasonCode reasonCode) {
}
