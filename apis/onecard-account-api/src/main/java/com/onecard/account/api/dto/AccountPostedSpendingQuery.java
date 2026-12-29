package com.onecard.account.api.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

public record AccountPostedSpendingQuery(@NotNull Instant before,
        @NotEmpty @Size(max = 365) List<@NotNull @Min(1) @Max(365) Integer> days) { }
