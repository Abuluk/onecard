package com.onecard.payment.dto;

import com.onecard.payment.api.dto.PaymentCreditCurrency;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record AdminCreatePaymentRefundDTO(
        @NotNull UUID paymentId,
        @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9._:-]+$") String refundRequestNo,
        @NotBlank @Pattern(regexp = "^(?!0+\\.00$)\\d{1,17}\\.\\d{2}$") String amount,
        @NotNull PaymentCreditCurrency currency,
        @NotBlank @Size(max = 256) String reason) {
}
