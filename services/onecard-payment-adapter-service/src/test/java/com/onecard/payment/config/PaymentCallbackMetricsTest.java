package com.onecard.payment.config;

import com.onecard.payment.api.dto.PaymentCallbackEventType;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.entity.PaymentCallbackEvent;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentCallbackMetricsTest {
    @Test
    void exportsBoundedSignatureEventAndLatencyMetrics() {
        PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        PaymentCallbackMetrics metrics = new PaymentCallbackMetrics(registry);
        Instant receivedAt = Instant.parse("2026-12-12T00:00:00Z");
        PaymentCallbackEvent callback = new PaymentCallbackEvent(UUID.randomUUID(), "ALIPAY_PRECREATE_DEV",
                "notify-1", PaymentCallbackEventType.PAYMENT, "provider-trade-1",
                UUID.randomUUID(), null, new BigDecimal("0.01"), PaymentCreditCurrency.CNY, "SUCCESS",
                "a".repeat(64), "notify-1", "VERIFIED", "RECEIVED", receivedAt, receivedAt);

        metrics.recordSignatureCheck(callback.channelId(), "verified");
        metrics.recordEvent(callback.channelId(), callback.eventType(), "accepted");
        metrics.finishProcessing(metrics.startProcessing(), callback, "completed", Duration.ofMillis(120));
        PaymentProviderMetrics providerMetrics = new PaymentProviderMetrics(registry);
        providerMetrics.measure(callback.channelId(), "ALIPAY_PRECREATE", "payment_query", () -> "response");
        providerMetrics.recordOutcome(callback.channelId(), "ALIPAY_PRECREATE", "payment_query", "SUCCEEDED");
        PaymentBusinessMetrics businessMetrics = new PaymentBusinessMetrics(registry);
        businessMetrics.recordAccountPostingDelay(callback.channelId(), "posted", Duration.ofMillis(80));
        businessMetrics.recordRefundConvergence(callback.channelId(), "reversed", Duration.ofSeconds(2));

        String exposition = registry.scrape();
        assertThat(exposition).contains("onecard_payment_callback_signature_checks_total");
        assertThat(exposition).contains("onecard_payment_callback_events_total");
        assertThat(exposition).contains("onecard_payment_callback_processing_duration_seconds_bucket");
        assertThat(exposition).contains("onecard_payment_callback_processing_delay_seconds_bucket");
        assertThat(exposition).contains("onecard_payment_provider_requests_total");
        assertThat(exposition).contains("onecard_payment_provider_request_duration_seconds_bucket");
        assertThat(exposition).contains("onecard_payment_provider_outcomes_total");
        assertThat(exposition).contains("onecard_payment_account_posting_delay_seconds_bucket");
        assertThat(exposition).contains("onecard_payment_refund_convergence_delay_seconds_bucket");
        assertThat(exposition).doesNotContain("payment_id", "notify-1", "provider-trade-1");
    }
}
