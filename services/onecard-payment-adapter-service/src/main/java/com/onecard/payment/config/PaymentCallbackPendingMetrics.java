package com.onecard.payment.config;

import com.onecard.payment.mapper.PaymentCallbackMapper;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.stereotype.Component;

@Component
public class PaymentCallbackPendingMetrics implements MeterBinder {
    private final PaymentCallbackMapper callbacks;

    public PaymentCallbackPendingMetrics(PaymentCallbackMapper callbacks) {
        this.callbacks = callbacks;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder("onecard.payment.callback.pending.events", callbacks, PaymentCallbackMapper::countPending)
                .description("Verified payment callbacks awaiting recovery processing")
                .tag("application", "onecard-payment-adapter-service")
                .register(registry);
    }
}
