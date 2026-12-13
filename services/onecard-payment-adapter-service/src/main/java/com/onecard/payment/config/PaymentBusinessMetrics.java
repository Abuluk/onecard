package com.onecard.payment.config;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class PaymentBusinessMetrics {
    private static final Logger LOG = LoggerFactory.getLogger(PaymentBusinessMetrics.class);
    private final MeterRegistry registry;

    public PaymentBusinessMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void recordAccountPostingDelay(String channelId, String result, Duration delay) {
        recordSafely("account_posting_delay", () -> Timer.builder("onecard.payment.account.posting.delay")
                .publishPercentileHistogram().tag("channel_id", channelId).tag("result", result)
                .register(registry).record(nonNegative(delay)));
    }

    public void recordRefundConvergence(String channelId, String result, Duration duration) {
        recordSafely("refund_convergence_delay", () -> Timer.builder("onecard.payment.refund.convergence.delay")
                .publishPercentileHistogram().tag("channel_id", channelId).tag("result", result)
                .register(registry).record(nonNegative(duration)));
    }

    private static void recordSafely(String metricName, Runnable recording) {
        try {
            recording.run();
        } catch (RuntimeException failure) {
            LOG.warn("payment_metric_recording_failed metric={} exceptionType={}", metricName,
                    failure.getClass().getName());
        }
    }

    private static Duration nonNegative(Duration duration) {
        return duration.isNegative() ? Duration.ZERO : duration;
    }
}
