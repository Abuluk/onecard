package com.onecard.notification.config;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

@Component
public class NotificationMetrics {
    private final MeterRegistry registry;
    private final Map<String, AtomicLong> deliveryBacklog = new LinkedHashMap<>();
    private final AtomicLong openDeadLetters = new AtomicLong();
    private final AtomicLong oldestPendingAgeSeconds = new AtomicLong();

    public NotificationMetrics(MeterRegistry registry) {
        this.registry = registry;
        for (String status : new String[] {"PENDING", "RETRY_WAITING", "RATE_LIMITED", "SENDING"}) {
            AtomicLong count = new AtomicLong();
            deliveryBacklog.put(status, count);
            Gauge.builder("onecard.notification.delivery.backlog", count, AtomicLong::get)
                    .tag("status", status).register(registry);
        }
        Gauge.builder("onecard.notification.dead.letters.open", openDeadLetters, AtomicLong::get).register(registry);
        Gauge.builder("onecard.notification.delivery.oldest.pending.age.seconds", oldestPendingAgeSeconds, AtomicLong::get)
                .register(registry);
    }

    public void eventReceived(String eventType, String result) {
        Counter.builder("onecard.notification.events.received").tag("event_type", eventType == null ? "unknown" : eventType)
                .tag("result", result).register(registry).increment();
    }

    public void deliveryResult(String channel, String providerProfile, String status) {
        Counter.builder("onecard.notification.delivery.results").tag("channel", channel)
                .tag("provider_profile", providerProfile).tag("status", status)
                .register(registry).increment();
    }

    public void providerResult(String channel, String providerProfile, String outcome) {
        Counter.builder("onecard.notification.provider.results").tag("channel", channel)
                .tag("provider_profile", providerProfile).tag("outcome", outcome)
                .register(registry).increment();
    }

    public void updateBacklog(Map<String, Long> counts, long openDeadLetterCount, long oldestAgeSeconds) {
        deliveryBacklog.forEach((status, gauge) -> gauge.set(counts.getOrDefault(status, 0L)));
        openDeadLetters.set(Math.max(0, openDeadLetterCount));
        oldestPendingAgeSeconds.set(Math.max(0, oldestAgeSeconds));
    }
}
