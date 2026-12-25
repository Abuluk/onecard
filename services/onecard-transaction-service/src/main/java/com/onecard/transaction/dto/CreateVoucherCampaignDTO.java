package com.onecard.transaction.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public record CreateVoucherCampaignDTO(
        @NotNull UUID operationId,
        @NotBlank @Size(max = 128) String name,
        @NotBlank @Size(max = 32) @Pattern(regexp = "满减券|次卡券|储值券") String type,
        @NotNull @DecimalMin(value = "0.01") @Digits(integer = 17, fraction = 2) BigDecimal value,
        @DecimalMin(value = "0.01") @Digits(integer = 17, fraction = 2) BigDecimal threshold,
        @Positive @Max(100_000) int quantity,
        @NotBlank @Size(max = 128) String audience,
        @NotBlank @Size(max = 256) String scene,
        @NotNull LocalDate validUntil,
        @Size(max = 128) String approvalDepartment) {
}
