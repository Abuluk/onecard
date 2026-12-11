package com.onecard.payment.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import java.util.UUID;

public record ChannelCallbackDTO(
        @NotBlank @Size(max = 128) String eventId,
        @NotBlank @Size(max = 64) String channelId,
        @NotNull PaymentCallbackEventType eventType,
        @NotBlank @Size(max = 128) String channelOrderNo,
        UUID paymentId,
        UUID refundId,
        @NotBlank @Pattern(regexp = "^(?!0+\\.00$)\\d{1,17}\\.\\d{2}$") String amount,
        @NotNull PaymentCreditCurrency currency,
        @NotBlank @Pattern(regexp = "^(SUCCESS|FAILED|PENDING)$") String outcome) {
}
