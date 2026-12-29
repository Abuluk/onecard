package com.onecard.transaction.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PublishConsumptionDiscountDTO(@NotNull UUID operationId, @NotBlank @Size(max = 100) String name,
        @DecimalMin("0.01") @DecimalMax("99.99") @Digits(integer = 2, fraction = 2) BigDecimal payPercent,
        @NotNull Boolean exclusive, @NotNull Instant startsAt, Instant endsAt,
        @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal reductionAmount,
        @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal minimumSpend,
        @Min(1) @Max(365) Integer windowDays) { }
