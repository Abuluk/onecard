package com.onecard.transaction.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record DecideVoucherApprovalDTO(@NotNull UUID operationId, @NotNull Boolean approved) {
}
