package com.onecard.payment.config;

import com.onecard.payment.api.dto.PaymentCallbackEventType;
import com.onecard.payment.entity.PaymentCallbackEvent;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class PaymentCallbackMetrics {
    private static final Logger LOG = LoggerFactory.getLogger(PaymentCallbackMetrics.class);
    private final MeterRegistry registry;

    public PaymentCallbackMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void recordSignatureCheck(String channelId, String result) {
        recordSafely("callback_signature", () -> Counter.builder("onecard.payment.callback.signature.checks")
                .tag("channel_id", channelId).tag("result", result).register(registry).increment());
    }

    public void recordEvent(String channelId, PaymentCallbackEventType eventType, String result) {
        recordSafely("callback_event", () -> Counter.builder("onecard.payment.callback.events")
                .tag("channel_id", channelId).tag("event_type", eventType.name()).tag("result", result)
                .register(registry).increment());
    }

    public long startProcessing() {
        return System.nanoTime();
    }

    public void finishProcessing(long processingStartedAt, PaymentCallbackEvent callback, String result,
            Duration processingDelay) {
        Duration processingDuration = Duration.ofNanos(System.nanoTime() - processingStartedAt);
        recordSafely("callback_processing", () -> Timer.builder("onecard.payment.callback.processing.duration")
                        .publishPercentileHistogram()
                        .tag("channel_id", callback.channelId())
                        .tag("event_type", callback.eventType().name())
                        .tag("result", result)
                        .register(registry)
                        .record(processingDuration));
        recordSafely("callback_processing_delay", () -> Timer.builder("onecard.payment.callback.processing.delay")
                .publishPercentileHistogram()
                .tag("channel_id", callback.channelId())
                .tag("event_type", callback.eventType().name())
                .tag("result", result)
                .register(registry)
                .record(processingDelay.isNegative() ? Duration.ZERO : processingDelay));
    }

    private static void recordSafely(String metricName, Runnable recording) {
        try {
            recording.run();
        } catch (RuntimeException failure) {
            LOG.warn("payment_metric_recording_failed metric={} exceptionType={}", metricName,
                    failure.getClass().getName());
        }
    }
}
