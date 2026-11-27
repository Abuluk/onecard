package com.onecard.device.dto;

import com.onecard.device.api.dto.DeviceProtocol;
import com.onecard.device.api.dto.DeviceType;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record RegisterDeviceDTO(
        @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
        @NotNull DeviceType deviceType,
        @NotNull DeviceProtocol protocol,
        @NotBlank @Pattern(regexp = "(?i)^[0-9a-f]{64}$") String certificateFingerprint,
        @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9:-]+$") String certificateSerialNumber,
        @NotNull @Future Instant certificateNotAfter) {
}
