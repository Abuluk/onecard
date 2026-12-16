package com.onecard.clearing.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record ReconciliationDifferenceQuery(UUID afterDifferenceId, @Size(max = 32) String afterRecordType,
        @Min(1) @Max(500) int limit) {
}
