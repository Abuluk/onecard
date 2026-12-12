package com.onecard.payment.api;

import java.time.Instant;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentAdapterReconciliationFallbackFactoryTest {
    @Test
    void returnsSafeUnavailableResultWhenPaymentAdapterCallFails() {
        PaymentAdapterReconciliationClient fallback = new PaymentAdapterReconciliationFallbackFactory()
                .create(new IllegalStateException("connection failed"));

        var result = fallback.findSnapshots("ALIPAY_PRECREATE_DEV", Instant.EPOCH, Instant.EPOCH.plusSeconds(60));

        assertThat(result.code()).isEqualTo("PAYMENT_ADAPTER_UNAVAILABLE");
        assertThat(result.data()).isNull();
    }
}
