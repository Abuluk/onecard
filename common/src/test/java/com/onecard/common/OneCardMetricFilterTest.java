package com.onecard.common;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OneCardMetricFilterTest {

    @Test
    void permitsApprovedMetricsAndContinuesRejectingUnknownMetrics() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        registry.config().meterFilter(new OneCardCommonAutoConfiguration().approvedMetricFilter());
        List<String> approvedMetrics = List.of(
                "onecard_device_authentication_rejections_total",
                "onecard_device_connection_timeouts_total",
                "onecard_device_connected_devices",
                "onecard_device_http_requests_total",
                "onecard_device_inbound_rejections_total",
                "onecard_device_operational_metrics_refresh_failures_total",
                "onecard_device_outbox_manual_review_events",
                "onecard_device_outbox_manual_review_total",
                "onecard_device_outbox_oldest_pending_age_seconds",
                "onecard_device_outbox_pending_events",
                "onecard_device_outbox_publish_failures_total",
                "onecard_device_outbox_publish_successes_total",
                "onecard_device_outbox_recovery_drain",
                "onecard_device_outbox_retries_total",
                "onecard_transaction_device_consumption_dlq_replays_total",
                "onecard_clearing_reconciliation_pending_imports",
                "onecard_clearing_reconciliation_metrics_refresh_enabled",
                "onecard_clearing_reconciliation_pending_imports_refresh_success_timestamp_seconds",
                "onecard.notification.delivery.backlog",
                "onecard.notification.delivery.results",
                "onecard.notification.delivery.oldest.pending.age.seconds",
                "onecard.notification.events.received",
                "onecard.notification.dead.letters.open",
                "onecard.notification.provider.results",
                "onecard.payment.callback.signature.checks",
                "onecard.payment.callback.events",
                "onecard.payment.callback.processing.duration",
                "onecard.payment.callback.processing.delay",
                "onecard.payment.callback.pending.events",
                "onecard.payment.provider.requests",
                "onecard.payment.provider.request.duration",
                "onecard.payment.provider.outcomes",
                "onecard.payment.refund.convergence.delay",
                "onecard.payment.account.posting.delay");

        for (String name : approvedMetrics) {
            registry.counter(name).increment();
            assertThat(registry.find(name).counter()).as(name).isNotNull();
        }

        registry.counter("unapproved_metric").increment();

        assertThat(registry.find("unapproved_metric").counter()).isNull();
    }
}
