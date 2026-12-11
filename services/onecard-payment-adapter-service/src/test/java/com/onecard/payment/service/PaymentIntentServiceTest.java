package com.onecard.payment.service;

import com.onecard.account.api.dto.AccountOperationType;
import com.onecard.account.api.dto.OperationStatus;
import com.onecard.common.exception.BizException;
import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentChannelStatus;
import com.onecard.payment.api.dto.PaymentClearingStatus;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.api.dto.PaymentIntentDTO;
import com.onecard.payment.api.dto.PaymentPlatformStatus;
import com.onecard.payment.api.dto.PaymentProviderOutcome;
import com.onecard.payment.api.dto.PaymentRefundStatus;
import com.onecard.payment.config.PaymentChannelProfile;
import com.onecard.payment.config.PaymentChannelRegistry;
import com.onecard.payment.entity.PaymentCredit;
import com.onecard.payment.entity.PaymentIntent;
import com.onecard.payment.mapper.PaymentChannelAttemptMapper;
import com.onecard.payment.mapper.PaymentIntentMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentIntentServiceTest {
    @Test
    void refusesToPersistAnIntentWhenTheProviderAdapterIsUnavailable() {
        PaymentIntentMapper mapper = mock(PaymentIntentMapper.class);
        PaymentChannelRegistry channels = mock(PaymentChannelRegistry.class);
        PaymentChannelProfile profile = profile();
        when(channels.requireEnabled(profile.channelId())).thenReturn(profile);
        when(channels.requireAdapter(profile)).thenThrow(new BizException("CHANNEL_ADAPTER_UNAVAILABLE", "missing"));
        PaymentIntentService service = new PaymentIntentService(mapper, channels,
                mock(PaymentChannelAttemptMapper.class), mock(PaymentCreditService.class),
                Clock.fixed(Instant.parse("2026-12-11T00:00:00Z"), ZoneOffset.UTC));

        assertThatThrownBy(() -> service.create(request())).isInstanceOf(BizException.class)
                .hasMessageContaining("missing");
        verify(mapper, never()).insert(any(), any(), any(), any());
    }

    @Test
    void postsAccountCreditOnlyAfterProviderReportsSuccess() {
        PaymentIntentMapper mapper = mock(PaymentIntentMapper.class);
        PaymentChannelRegistry channels = mock(PaymentChannelRegistry.class);
        PaymentChannelAttemptMapper attempts = mock(PaymentChannelAttemptMapper.class);
        PaymentCreditService credits = mock(PaymentCreditService.class);
        PaymentProviderAdapter adapter = mock(PaymentProviderAdapter.class);
        PaymentChannelProfile profile = profile();
        PaymentIntent payment = intent();
        when(mapper.claimSubmission(payment.paymentId(), Instant.parse("2026-12-11T00:00:00Z"))).thenReturn(true);
        when(mapper.findById(payment.paymentId())).thenReturn(payment);
        when(channels.requireEnabled(profile.channelId())).thenReturn(profile);
        when(channels.requireAdapter(profile)).thenReturn(adapter);
        when(attempts.begin(eq(payment.paymentId()), eq("PAYMENT_CREATE"), eq(payment.merchantOrderNo()), any()))
                .thenReturn(UUID.randomUUID());
        when(adapter.create(profile, payment)).thenReturn(new PaymentProviderAdapter.ProviderPaymentResult(
                "provider-order-1", "OK", PaymentProviderOutcome.SUCCEEDED, "a".repeat(64)));
        when(credits.submit(any())).thenReturn(new PaymentCredit(payment.operationId(), payment.accountId(),
                payment.amount(), payment.currency(), "PAYMENT_CHANNEL", "PAYMENT_INTENT:" + payment.paymentId(),
                PaymentCredit.State.COMPLETED, UUID.randomUUID(), "COMPLETED"));
        PaymentIntentService service = new PaymentIntentService(mapper, channels, attempts, credits,
                Clock.fixed(Instant.parse("2026-12-11T00:00:00Z"), ZoneOffset.UTC));

        service.submitIfCreated(payment);

        verify(mapper).updateChannelOutcome(payment.paymentId(), "provider-order-1", PaymentPlatformStatus.SUCCEEDED,
                PaymentChannelStatus.SUCCEEDED, "OK", Instant.parse("2026-12-11T00:00:00Z"));
        verify(credits).submit(any());
        verify(mapper).updateAccountOutcome(eq(payment.paymentId()), eq(PaymentAccountStatus.POSTED), any(),
                eq(null), eq(Instant.parse("2026-12-11T00:00:00Z")));
    }

    private static PaymentIntentDTO request() {
        return new PaymentIntentDTO("operation-1", UUID.randomUUID(), "5.00", PaymentCreditCurrency.CNY,
                "ALIPAY_DEV", "merchant-order-1", Instant.parse("2026-12-11T00:05:00Z"));
    }

    private static PaymentChannelProfile profile() {
        return new PaymentChannelProfile("ALIPAY_DEV", com.onecard.payment.api.dto.PaymentProvider.ALIPAY,
                "TEST_PRODUCT", com.onecard.payment.api.dto.PaymentEnvironment.SANDBOX, "https://sandbox.example.test",
                "merchant-ref", "sign-key-ref", "platform-cert-ref", "/callbacks", "query", "refund",
                "settlement-v1", "0.01", "callback-secret-ref", "PROVIDER", true);
    }

    private static PaymentIntent intent() {
        return new PaymentIntent(UUID.randomUUID(), "operation-1", UUID.randomUUID(), new BigDecimal("5.00"),
                PaymentCreditCurrency.CNY, "ALIPAY_DEV", "merchant-order-1", null, PaymentPlatformStatus.SUBMITTING,
                PaymentChannelStatus.NOT_SUBMITTED, PaymentAccountStatus.NOT_SUBMITTED,
                PaymentRefundStatus.NOT_REQUESTED, PaymentClearingStatus.UNMATCHED, null, null, "a".repeat(64),
                Instant.parse("2026-12-11T00:05:00Z"), Instant.parse("2026-12-11T00:00:00Z"),
                Instant.parse("2026-12-11T00:00:00Z"));
    }
}
