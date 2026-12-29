package com.onecard.transaction.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record ChangeConsumptionDiscountStatusDTO(@NotNull UUID operationId, @NotNull Boolean enabled) { }
