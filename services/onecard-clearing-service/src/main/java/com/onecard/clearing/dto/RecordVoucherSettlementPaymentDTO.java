package com.onecard.clearing.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record RecordVoucherSettlementPaymentDTO(
        @NotNull UUID operationId,
        @NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal amount,
        @NotBlank @Size(max = 128) String paymentReference,
        @NotNull Instant paidAt,
        @NotBlank @Size(max = 512) String comment) {
}
