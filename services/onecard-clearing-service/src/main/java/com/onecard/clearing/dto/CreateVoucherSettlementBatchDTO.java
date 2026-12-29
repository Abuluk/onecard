package com.onecard.clearing.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;

public record CreateVoucherSettlementBatchDTO(
        @NotNull UUID operationId,
        @NotNull LocalDate businessDay,
        UUID supersedesBatchId,
        @Size(max = 512) String recheckReason) {
}
