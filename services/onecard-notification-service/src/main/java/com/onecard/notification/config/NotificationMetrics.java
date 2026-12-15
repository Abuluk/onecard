package com.onecard.notification.config;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class NotificationMetrics {
    private final MeterRegistry registry;

    public NotificationMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void eventReceived(String eventType, String result) {
        Counter.builder("onecard.notification.events.received").tag("event_type", eventType == null ? "unknown" : eventType)
                .tag("result", result).register(registry).increment();
    }

    public void deliveryResult(String channel, String status) {
        Counter.builder("onecard.notification.delivery.results").tag("channel", channel).tag("status", status)
                .register(registry).increment();
    }

    public void providerResult(String channel, String outcome) {
        Counter.builder("onecard.notification.provider.results").tag("channel", channel).tag("outcome", outcome)
                .register(registry).increment();
    }
}
