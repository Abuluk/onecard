package com.onecard.device.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.Instant;

public record DeviceAuditEventQuery(
        @Min(1) @Max(1_000_000) Integer page,
        @Min(1) @Max(100) Integer size,
        @Pattern(regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
        String auditEventId,
        @Pattern(regexp = "^[A-Fa-f0-9]{32}$") String traceId,
        @Size(min = 1, max = 128) @Pattern(regexp = "^[A-Za-z0-9._:-]{1,128}$") String referenceId,
        @Size(min = 1, max = 48) @Pattern(regexp = "^[A-Z0-9_]{1,48}$") String action,
        @Size(min = 1, max = 24) @Pattern(regexp = "^[A-Z0-9_]{1,24}$") String outcome,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant fromTime,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant toTime) {

    @AssertTrue(message = "fromTime must be earlier than toTime")
    public boolean isTimeRangeValid() {
        return fromTime == null || toTime == null || fromTime.isBefore(toTime);
    }
}
