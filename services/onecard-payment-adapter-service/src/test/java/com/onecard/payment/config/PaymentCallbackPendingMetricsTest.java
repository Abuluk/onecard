package com.onecard.payment.config;

import com.onecard.payment.mapper.PaymentCallbackMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PaymentCallbackPendingMetricsTest {
    @Test
    void exposesThePendingCallbackCountAsAGauge() {
        PaymentCallbackMapper callbacks = mock(PaymentCallbackMapper.class);
        when(callbacks.countPending()).thenReturn(3L);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        PaymentCallbackPendingMetrics metrics = new PaymentCallbackPendingMetrics(callbacks);

        metrics.bindTo(registry);

        assertThat(registry.get("onecard.payment.callback.pending.events").gauge().value()).isEqualTo(3);
    }
}
