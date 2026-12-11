package com.onecard.access.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** One source-ordered personnel event and its complete desired access assignment set. */
public record PersonnelAccessSyncDTO(
        @NotNull @Valid PersonnelMasterEventDTO event,
        @NotNull @Size(max = 1000) List<@NotNull @Valid PersonnelAccessAssignmentDTO> assignments) {
    public PersonnelAccessSyncDTO {
        if (assignments != null) assignments = List.copyOf(assignments);
    }
}
