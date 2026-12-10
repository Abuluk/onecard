package com.onecard.access.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.UUID;

/** Synthetic or source-minimized HR master event. Personal fields are input-only and are never copied into access permissions. */
public record PersonnelMasterEventDTO(
        @NotNull UUID eventId,
        @Positive long sourceRevision,
        @NotBlank @Size(max = 128) String personId,
        @NotBlank @Size(max = 128) String fullName,
        @NotBlank @Size(max = 64) String departmentCode,
        @NotBlank @Size(max = 32) String personnelType,
        @NotNull PersonnelEmploymentStatus employmentStatus,
        @NotBlank @Size(max = 128) String documentReference,
        @NotNull LocalDate hireDate,
        LocalDate terminationDate,
        @NotBlank @Size(max = 128) String cardCredentialRef) {
}
