package com.onecard.account.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record CreateSubsidyBatchDTO(
        @NotNull UUID operationId,
        @NotBlank @Size(max = 128) String name,
        @NotBlank @Size(max = 128) String department,
        @NotNull SubsidyScopeType scopeType,
        @Size(max = 64) String subjectSource,
        @NotNull @Size(max = 5000) List<@NotNull UUID> accountIds,
        @NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal amountPerRecipient,
        @NotBlank @Size(max = 256) String reason) {
}
