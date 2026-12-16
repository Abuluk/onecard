package com.onecard.notification.config;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NotificationMetricsTest {
    @Test
    void exportsProviderProfileAsALowCardinalityLabel() {
        PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        NotificationMetrics metrics = new NotificationMetrics(registry);

        metrics.eventReceived("PAYMENT_STATUS", "accepted");
        metrics.providerResult("SMS", "fake-sms", "RATE_LIMITED");
        metrics.deliveryResult("SMS", "fake-sms", "RATE_LIMITED");
        metrics.updateBacklog(Map.of("PENDING", 2L, "RATE_LIMITED", 1L), 1, 12);

        assertThat(registry.scrape())
                .contains("onecard_notification_events_received_total{event_type=\"PAYMENT_STATUS\",result=\"accepted\"} 1.0")
                .contains("onecard_notification_provider_results_total{channel=\"SMS\",outcome=\"RATE_LIMITED\",provider_profile=\"fake-sms\"} 1.0")
                .contains("onecard_notification_delivery_results_total{channel=\"SMS\",provider_profile=\"fake-sms\",status=\"RATE_LIMITED\"} 1.0")
                .contains("onecard_notification_delivery_backlog{status=\"PENDING\"} 2.0")
                .contains("onecard_notification_delivery_backlog{status=\"RATE_LIMITED\"} 1.0")
                .contains("onecard_notification_dead_letters_open 1.0")
                .contains("onecard_notification_delivery_oldest_pending_age_seconds 12.0");
    }
}
