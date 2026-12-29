package com.onecard.risk.dto;

import com.onecard.risk.api.dto.AddBlacklistDTO;
import com.onecard.risk.api.dto.BlacklistSubjectType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public record CreateRiskBlacklistEntryDTO(
        @NotNull BlacklistSubjectType subjectType,
        @NotNull UUID subjectId,
        @NotNull Instant activeFrom,
        Instant activeUntil,
        @NotBlank @Size(max = 256) String reason) {
    public AddBlacklistDTO toCommand() {
        return new AddBlacklistDTO(subjectType, subjectId, activeFrom, activeUntil, reason);
    }
}
