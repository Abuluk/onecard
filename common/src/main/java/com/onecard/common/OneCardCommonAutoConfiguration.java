package com.onecard.common;

import com.onecard.common.exception.GlobalExceptionHandler;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.config.MeterFilter;
import jakarta.servlet.Filter;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

import java.util.Set;

@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@Import(GlobalExceptionHandler.class)
public class OneCardCommonAutoConfiguration {

    private static final Set<String> APPROVED_CUSTOM_METRIC_NAMES = Set.of(
            "onecard_clearing_reconciliation_pending_imports",
            "onecard_clearing_reconciliation_metrics_refresh_enabled",
            "onecard_clearing_reconciliation_pending_imports_refresh_success_timestamp_seconds",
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
            "onecard.notification.delivery.backlog",
            "onecard.notification.delivery.results",
            "onecard.notification.delivery.oldest.pending.age.seconds",
            "onecard.notification.events.received",
            "onecard.notification.dead.letters.open",
            "onecard.notification.provider.results",
            "onecard.payment.account.posting.delay",
            "onecard.payment.callback.events",
            "onecard.payment.callback.pending.events",
            "onecard.payment.callback.processing.delay",
            "onecard.payment.callback.processing.duration",
            "onecard.payment.callback.signature.checks",
            "onecard.payment.provider.outcomes",
            "onecard.payment.provider.request.duration",
            "onecard.payment.provider.requests",
            "onecard.payment.refund.convergence.delay",
            "onecard_transaction_device_consumption_dlq_replays_total");

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE + 2)
    Filter traceparentResponseFilter(Tracer tracer, Propagator propagator) {
        return new TraceparentResponseFilter(tracer, propagator);
    }

    @Bean
    MeterFilter approvedMetricFilter() {
        return MeterFilter.denyUnless(OneCardCommonAutoConfiguration::isApprovedMetric);
    }

    private static boolean isApprovedMetric(Meter.Id id) {
        String name = id.getName();
        return name.equals("http.server.requests")
                || name.equals("http.client.requests")
                || name.startsWith("jvm.")
                || name.startsWith("process.")
                || name.startsWith("system.cpu.")
                || name.equals("hikaricp.connections.active")
                || name.equals("hikaricp.connections.idle")
                || name.equals("hikaricp.connections.pending")
                || name.equals("hikaricp.connections.max")
                || name.equals("hikaricp.connections.min")
                || name.equals("hikaricp.connections.timeout")
                || name.equals("hikaricp.connections.acquire")
                || name.equals("hikaricp.connections.usage")
                || name.startsWith("executor.")
                || APPROVED_CUSTOM_METRIC_NAMES.contains(name);
    }
}
