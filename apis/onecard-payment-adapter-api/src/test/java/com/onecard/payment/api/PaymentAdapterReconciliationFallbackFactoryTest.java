package com.onecard.payment.api;

import java.time.Instant;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotQuery;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentAdapterReconciliationFallbackFactoryTest {
    @Test
    void returnsSafeUnavailableResultWhenPaymentAdapterCallFails() {
        PaymentAdapterReconciliationClient fallback = new PaymentAdapterReconciliationFallbackFactory()
                .create(new IllegalStateException("connection failed"));

        var query = new PaymentReconciliationSnapshotQuery("ALIPAY_PRECREATE_DEV", Instant.EPOCH,
                Instant.EPOCH.plusSeconds(60), null, 100, null);
        var result = fallback.findSnapshots(query);

        assertThat(result.code()).isEqualTo("PAYMENT_ADAPTER_UNAVAILABLE");
        assertThat(result.data()).isNull();
    }
}
