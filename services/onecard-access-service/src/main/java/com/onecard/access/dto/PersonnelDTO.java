package com.onecard.access.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PersonnelDTO(
        @NotBlank @Size(max = 128) String personId,
        @NotBlank @Size(max = 128) String displayName,
        @Size(max = 64) String departmentCode,
        @NotBlank @Size(max = 32) String personnelType,
        @NotBlank @Size(max = 24) String employmentStatus) {
}
