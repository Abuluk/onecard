package com.onecard.access.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/** Access-domain assignment context joined to an HR status event by stable personId. */
public record PersonnelAccessAssignmentDTO(
        @NotBlank @Size(max = 128) String permissionRef,
        @NotBlank @Size(max = 128) String scopeRef,
        @NotNull Instant validFrom,
        @NotNull Instant validUntil) {
}
