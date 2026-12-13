package com.onecard.payment.config;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class PaymentProviderMetrics {
    private static final Logger LOG = LoggerFactory.getLogger(PaymentProviderMetrics.class);
    private final MeterRegistry registry;

    public PaymentProviderMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public <T> T measure(String channelId, String product, String operation, Supplier<T> providerCall) {
        long startedAt = System.nanoTime();
        String result = "response";
        try {
            return providerCall.get();
        } catch (RuntimeException failure) {
            result = "error";
            throw failure;
        } finally {
            try {
                Counter.builder("onecard.payment.provider.requests")
                        .tag("channel_id", channelId)
                        .tag("product", product)
                        .tag("operation", operation)
                        .tag("result", result)
                        .register(registry)
                        .increment();
                Timer.builder("onecard.payment.provider.request.duration")
                        .publishPercentileHistogram()
                        .tag("channel_id", channelId)
                        .tag("product", product)
                        .tag("operation", operation)
                        .tag("result", result)
                        .register(registry)
                        .record(java.time.Duration.ofNanos(System.nanoTime() - startedAt));
            } catch (RuntimeException metricFailure) {
                LOG.warn("payment_metric_recording_failed metric=provider_request exceptionType={}",
                        metricFailure.getClass().getName());
            }
        }
    }

    public void recordOutcome(String channelId, String product, String operation, String outcome) {
        try {
            Counter.builder("onecard.payment.provider.outcomes")
                    .tag("channel_id", channelId)
                    .tag("product", product)
                    .tag("operation", operation)
                    .tag("outcome", outcome)
                    .register(registry)
                    .increment();
        } catch (RuntimeException metricFailure) {
            LOG.warn("payment_metric_recording_failed metric=provider_outcome exceptionType={}",
                    metricFailure.getClass().getName());
        }
    }
}
