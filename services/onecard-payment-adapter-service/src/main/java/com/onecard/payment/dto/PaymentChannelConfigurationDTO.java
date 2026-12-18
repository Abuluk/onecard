package com.onecard.payment.dto;

import com.onecard.payment.api.dto.PaymentEnvironment;
import com.onecard.payment.api.dto.PaymentProvider;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record PaymentChannelConfigurationDTO(
        @NotNull PaymentProvider provider,
        @NotBlank @Pattern(regexp = "ALIPAY_(PRECREATE|BARCODE)") String product,
        @NotNull PaymentEnvironment environment,
        @NotBlank @Size(max = 512) String endpointRef,
        @NotBlank @Size(max = 128) String merchantRef,
        @NotBlank @Size(max = 512) String notifyUrl,
        @NotBlank @Size(max = 64) String refundPolicy,
        @NotBlank @Size(max = 64) String settlementRuleVersion,
        @NotBlank @Size(max = 32) String approvedTestAmount,
        boolean enabled,
        @Positive Long revision) {
}
