package com.onecard.access.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record AccessPermissionDTO(
        @NotBlank @Size(max = 64) String tenantId,
        @NotBlank @Size(max = 64) String sourceSystem,
        @NotBlank @Size(max = 128) String sourceSubjectRef,
        @NotBlank @Size(max = 128) String permissionRef,
        @NotBlank @Size(max = 128) String scopeRef,
        @Min(1) long sourceRevision,
        @NotNull Instant validFrom,
        @NotNull Instant validUntil,
        @NotNull AccessPermissionStatus status) {

    @AssertTrue(message = "Permission must expire after it becomes valid")
    @JsonIgnore
    public boolean isValidTimeWindow() {
        return validFrom != null && validUntil != null && validUntil.isAfter(validFrom);
    }
}
