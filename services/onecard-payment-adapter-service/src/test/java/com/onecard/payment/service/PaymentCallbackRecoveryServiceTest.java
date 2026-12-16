package com.onecard.payment.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentCallbackEventType;
import com.onecard.payment.api.dto.PaymentChannelStatus;
import com.onecard.payment.api.dto.PaymentClearingStatus;
import com.onecard.payment.api.dto.PaymentCreditConfirmationDTO;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.api.dto.PaymentPlatformStatus;
import com.onecard.payment.api.dto.PaymentRefundStatus;
import com.onecard.payment.entity.PaymentCallbackEvent;
import com.onecard.payment.entity.PaymentCredit;
import com.onecard.payment.entity.PaymentIntent;
import com.onecard.payment.config.PaymentBusinessMetrics;
import com.onecard.payment.config.PaymentCallbackMetrics;
import com.onecard.payment.mapper.PaymentCallbackMapper;
import com.onecard.payment.mapper.PaymentIntentMapper;
import com.onecard.payment.mapper.PaymentRefundMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentCallbackRecoveryServiceTest {
    @Test
    void postsOneIdempotentCreditForARepeatedVerifiedPaymentNotification() {
        PaymentCallbackMapper callbacks = mock(PaymentCallbackMapper.class);
        PaymentIntentMapper payments = mock(PaymentIntentMapper.class);
        PaymentCreditService credits = mock(PaymentCreditService.class);
        PaymentIntent payment = payment();
        PaymentCallbackEvent callback = new PaymentCallbackEvent(UUID.randomUUID(), payment.channelId(), "notify-1",
                PaymentCallbackEventType.PAYMENT, "alipay-trade-1", payment.paymentId(), null,
                new BigDecimal("0.01"), PaymentCreditCurrency.CNY, "SUCCESS", "a".repeat(64), "notify-1",
                "VERIFIED", "RECEIVED", Instant.parse("2026-12-11T00:00:00Z"),
                Instant.parse("2026-12-11T00:00:00Z"));
        AtomicBoolean processed = new AtomicBoolean();
        when(callbacks.nextPending(128)).thenAnswer(invocation -> processed.get() ? List.of() : List.of(callback));
        when(payments.nextAccountRecoveryBatch(128)).thenReturn(List.of());
        when(payments.findById(payment.paymentId())).thenReturn(payment);
        when(credits.submit(any())).thenReturn(new PaymentCredit(payment.operationId(), payment.accountId(),
                payment.amount(), payment.currency(), "PAYMENT_CHANNEL", "PAYMENT_INTENT:" + payment.paymentId(),
                PaymentCredit.State.COMPLETED, UUID.randomUUID(), "COMPLETED"));
        org.mockito.Mockito.doAnswer(invocation -> {
            processed.set(true);
            return true;
        }).when(callbacks).markProcessed(eq(callback.callbackId()), eq("PROCESSED"), any());
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        PaymentCallbackMetrics metrics = new PaymentCallbackMetrics(meterRegistry);
        PaymentBusinessMetrics businessMetrics = new PaymentBusinessMetrics(meterRegistry);
        PaymentNotificationOutboxService notificationOutbox = mock(PaymentNotificationOutboxService.class);
        PaymentCallbackRecoveryService recovery = new PaymentCallbackRecoveryService(callbacks, payments,
                mock(PaymentRefundMapper.class), credits, null, notificationOutbox,
                mock(AccountServiceClient.class),
                Clock.fixed(Instant.parse("2026-12-11T00:00:01Z"), ZoneOffset.UTC), metrics, businessMetrics);

        recovery.recoverNext();
        recovery.recoverNext();

        verify(credits, times(1)).submit(new PaymentCreditConfirmationDTO(payment.operationId(), payment.accountId(),
                "0.01", payment.currency(), "PAYMENT_CHANNEL", "PAYMENT_INTENT:" + payment.paymentId()));
        verify(payments).updateChannelOutcome(payment.paymentId(), "alipay-trade-1", PaymentPlatformStatus.SUCCEEDED,
                PaymentChannelStatus.SUCCEEDED, null, Instant.parse("2026-12-11T00:00:01Z"));
        verify(payments).updateAccountOutcome(eq(payment.paymentId()), eq(PaymentAccountStatus.POSTED), any(),
                eq(null), eq(Instant.parse("2026-12-11T00:00:01Z")));
        verify(notificationOutbox, times(2)).record(payment);
        assertThat(meterRegistry.timer("onecard.payment.callback.processing.duration", "channel_id",
                payment.channelId(), "event_type", "PAYMENT", "result", "completed").count()).isEqualTo(1);
        assertThat(meterRegistry.timer("onecard.payment.callback.processing.delay", "channel_id",
                payment.channelId(), "event_type", "PAYMENT", "result", "completed").count()).isEqualTo(1);
        assertThat(meterRegistry.timer("onecard.payment.account.posting.delay", "channel_id",
                payment.channelId(), "result", "posted").count()).isEqualTo(1);
    }

    private static PaymentIntent payment() {
        Instant now = Instant.parse("2026-12-11T00:00:00Z");
        return new PaymentIntent(UUID.fromString("550e8400-e29b-41d4-a716-446655440010"), "operation-1",
                UUID.fromString("550e8400-e29b-41d4-a716-446655440000"), new BigDecimal("0.01"),
                PaymentCreditCurrency.CNY, "ALIPAY_PRECREATE_DEV", "merchant-order-1", null,
                PaymentPlatformStatus.PENDING, PaymentChannelStatus.ACCEPTED, PaymentAccountStatus.NOT_SUBMITTED,
                PaymentRefundStatus.NOT_REQUESTED, PaymentClearingStatus.UNMATCHED, null, null, "a".repeat(64),
                now.plusSeconds(300), now, now);
    }
}
