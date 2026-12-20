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
import com.onecard.payment.config.PaymentBusinessMetrics;
import com.onecard.payment.entity.PaymentCredit;
import com.onecard.payment.entity.PaymentIntent;
import com.onecard.payment.mapper.PaymentChannelAttemptMapper;
import com.onecard.payment.mapper.PaymentIntentMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentIntentServiceTest {
    @Test
    void listsAndCountsOrdersForTheRequestedAccount() {
        PaymentIntentMapper mapper = mock(PaymentIntentMapper.class);
        UUID accountId = UUID.randomUUID();
        List<PaymentIntent> expected = List.of(intent());
        when(mapper.findByAccountId(accountId, 2, 20)).thenReturn(expected);
        when(mapper.countByAccountId(accountId)).thenReturn(41L);
        PaymentIntentService service = new PaymentIntentService(mapper, mock(PaymentChannelRegistry.class),
                mock(PaymentChannelAttemptMapper.class), mock(PaymentCreditService.class), null,
                Clock.fixed(Instant.parse("2026-12-11T00:00:00Z"), ZoneOffset.UTC));

        assertThat(service.listByAccountId(accountId, 2, 20)).containsExactlyElementsOf(expected);
        assertThat(service.countByAccountId(accountId)).isEqualTo(41L);
        verify(mapper).findByAccountId(accountId, 2, 20);
        verify(mapper).countByAccountId(accountId);
    }

    @Test
    void submitsSandboxRechargeAtTheRequestedAmount() {
        PaymentIntentMapper mapper = mock(PaymentIntentMapper.class);
        PaymentChannelRegistry channels = mock(PaymentChannelRegistry.class);
        PaymentChannelAttemptMapper attempts = mock(PaymentChannelAttemptMapper.class);
        PaymentProviderAdapter adapter = mock(PaymentProviderAdapter.class);
        PaymentChannelProfile profile = precreateProfile();
        Instant now = Instant.parse("2026-12-11T00:00:00Z");
        PaymentIntentDTO request = new PaymentIntentDTO("amount-1-23", UUID.randomUUID(), "1.23",
                PaymentCreditCurrency.CNY, profile.channelId(), "merchant-order-amount-1-23",
                now.plusSeconds(300));
        UUID[] paymentId = new UUID[1];
        UUID attemptId = UUID.randomUUID();
        AtomicReference<PaymentPlatformStatus> platformStatus = new AtomicReference<>(PaymentPlatformStatus.CREATED);
        AtomicReference<PaymentChannelStatus> channelStatus = new AtomicReference<>(PaymentChannelStatus.NOT_SUBMITTED);
        AtomicReference<String> paymentPayload = new AtomicReference<>();
        doAnswer(invocation -> {
            paymentId[0] = invocation.getArgument(0);
            return null;
        }).when(mapper).insert(any(), eq(request), any(), any());
        doAnswer(invocation -> {
            platformStatus.set(invocation.getArgument(2));
            channelStatus.set(invocation.getArgument(3));
            return true;
        }).when(mapper).updateChannelOutcome(any(), any(), any(), any(), any(), any());
        doAnswer(invocation -> {
            paymentPayload.set(invocation.getArgument(1));
            return true;
        }).when(mapper).updatePaymentPayload(any(), any(), any());
        when(mapper.findById(any())).thenAnswer(invocation -> new PaymentIntent(paymentId[0], request.operationId(),
                request.accountId(), new BigDecimal(request.amount()), request.currency(), request.channelId(),
                request.merchantOrderNo(), null, platformStatus.get(), channelStatus.get(),
                PaymentAccountStatus.NOT_SUBMITTED, PaymentRefundStatus.NOT_REQUESTED,
                PaymentClearingStatus.UNMATCHED, null, null, "a".repeat(64), request.expiresAt(), now, now,
                paymentPayload.get()));
        when(mapper.claimSubmission(any(), eq(now))).thenReturn(true);
        when(channels.requireEnabled(profile.channelId())).thenReturn(profile);
        when(channels.requireAdapter(profile)).thenReturn(adapter);
        when(attempts.begin(any(), eq("PAYMENT_CREATE"), eq(request.merchantOrderNo()), any())).thenReturn(attemptId);
        when(adapter.create(eq(profile), any(), eq(null))).thenReturn(new PaymentProviderAdapter.ProviderPaymentResult(
                null, "10000", PaymentProviderOutcome.PENDING, "b".repeat(64), "https://qr.example.test/1-23"));
        PaymentIntentService service = new PaymentIntentService(mapper, channels, attempts,
                mock(PaymentCreditService.class), Clock.fixed(now, ZoneOffset.UTC));

        PaymentIntent created = service.create(request);

        assertThat(created.amount()).isEqualByComparingTo("1.23");
        assertThat(created.paymentPayload()).isEqualTo("https://qr.example.test/1-23");
        verify(adapter).create(eq(profile), any(), eq(null));
    }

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
        when(adapter.create(profile, payment, null)).thenReturn(new PaymentProviderAdapter.ProviderPaymentResult(
                "provider-order-1", "OK", PaymentProviderOutcome.SUCCEEDED, "a".repeat(64)));
        when(credits.submit(any())).thenReturn(new PaymentCredit(payment.operationId(), payment.accountId(),
                payment.amount(), payment.currency(), "PAYMENT_CHANNEL", "PAYMENT_INTENT:" + payment.paymentId(),
                PaymentCredit.State.COMPLETED, UUID.randomUUID(), "COMPLETED"));
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        PaymentIntentService service = new PaymentIntentService(mapper, channels, attempts, credits, null,
                Clock.fixed(Instant.parse("2026-12-11T00:00:00Z"), ZoneOffset.UTC),
                new PaymentBusinessMetrics(meterRegistry));

        service.submitIfCreated(payment);

        verify(mapper).updateChannelOutcome(payment.paymentId(), "provider-order-1", PaymentPlatformStatus.SUCCEEDED,
                PaymentChannelStatus.SUCCEEDED, "OK", Instant.parse("2026-12-11T00:00:00Z"));
        verify(credits).submit(any());
        verify(mapper).updateAccountOutcome(eq(payment.paymentId()), eq(PaymentAccountStatus.POSTED), any(),
                eq(null), eq(Instant.parse("2026-12-11T00:00:00Z")));
        assertThat(meterRegistry.timer("onecard.payment.account.posting.delay", "channel_id",
                payment.channelId(), "result", "posted").count()).isEqualTo(1);
    }

    @Test
    void convergesATimedOutSubmissionAfterProviderQueryConfirmsSuccess() {
        PaymentIntentMapper mapper = mock(PaymentIntentMapper.class);
        PaymentChannelRegistry channels = mock(PaymentChannelRegistry.class);
        PaymentChannelAttemptMapper attempts = mock(PaymentChannelAttemptMapper.class);
        PaymentCreditService credits = mock(PaymentCreditService.class);
        PaymentProviderAdapter adapter = mock(PaymentProviderAdapter.class);
        PaymentIntent payment = intent();
        Instant now = Instant.parse("2026-12-11T00:00:00Z");
        PaymentIntent unknown = new PaymentIntent(payment.paymentId(), payment.operationId(), payment.accountId(),
                payment.amount(), payment.currency(), payment.channelId(), payment.merchantOrderNo(), null,
                PaymentPlatformStatus.UNKNOWN, PaymentChannelStatus.UNKNOWN, PaymentAccountStatus.NOT_SUBMITTED,
                payment.refundStatus(), payment.clearingStatus(), null, "CHANNEL_OUTCOME_UNKNOWN",
                payment.requestDigest(), payment.expiresAt(), payment.createdAt(), payment.updatedAt());
        PaymentIntent succeeded = new PaymentIntent(payment.paymentId(), payment.operationId(), payment.accountId(),
                payment.amount(), payment.currency(), payment.channelId(), payment.merchantOrderNo(),
                "provider-trade-1", PaymentPlatformStatus.SUCCEEDED, PaymentChannelStatus.SUCCEEDED,
                PaymentAccountStatus.POSTED, payment.refundStatus(), payment.clearingStatus(), UUID.randomUUID(), null,
                payment.requestDigest(), payment.expiresAt(), payment.createdAt(), now);
        PaymentChannelProfile profile = profile();
        UUID createAttempt = UUID.randomUUID();
        UUID queryAttempt = UUID.randomUUID();
        when(mapper.claimSubmission(payment.paymentId(), now)).thenReturn(true);
        when(mapper.findById(payment.paymentId())).thenReturn(payment, unknown, unknown, succeeded);
        when(channels.requireEnabled(profile.channelId())).thenReturn(profile);
        when(channels.requireAdapter(profile)).thenReturn(adapter);
        when(attempts.begin(eq(payment.paymentId()), eq("PAYMENT_CREATE"), eq(payment.merchantOrderNo()), any()))
                .thenReturn(createAttempt);
        when(attempts.begin(eq(payment.paymentId()), eq("PAYMENT_QUERY"), eq(payment.merchantOrderNo()), any()))
                .thenReturn(queryAttempt);
        when(adapter.create(profile, payment, null)).thenThrow(new IllegalStateException("socket timeout"));
        when(adapter.query(profile, unknown)).thenReturn(new PaymentProviderAdapter.ProviderPaymentResult(
                "provider-trade-1", "10000", PaymentProviderOutcome.SUCCEEDED, "a".repeat(64)));
        when(credits.submit(any())).thenReturn(new PaymentCredit(payment.operationId(), payment.accountId(),
                payment.amount(), payment.currency(), "PAYMENT_CHANNEL", "PAYMENT_INTENT:" + payment.paymentId(),
                PaymentCredit.State.COMPLETED, succeeded.accountJournalId(), "COMPLETED"));
        PaymentIntentService service = new PaymentIntentService(mapper, channels, attempts, credits,
                Clock.fixed(now, ZoneOffset.UTC));

        PaymentIntent unresolved = service.submitIfCreated(payment);
        PaymentIntent recovered = service.queryProviderState(payment.paymentId());

        assertThat(unresolved.platformStatus()).isEqualTo(PaymentPlatformStatus.UNKNOWN);
        assertThat(recovered.platformStatus()).isEqualTo(PaymentPlatformStatus.SUCCEEDED);
        assertThat(recovered.accountStatus()).isEqualTo(PaymentAccountStatus.POSTED);
        verify(adapter).create(profile, payment, null);
        verify(adapter).query(profile, unknown);
        verify(credits).submit(any());
        verify(attempts).complete(createAttempt, "UNKNOWN", null, null, "PROVIDER_RESULT_UNKNOWN", now);
        verify(attempts).complete(queryAttempt, "SUCCEEDED", "10000", "a".repeat(64), null, now);
    }

    @Test
    void keepsPaymentUnknownWhenProviderQueryFailsAndDoesNotPostAccountCredit() {
        PaymentIntentMapper mapper = mock(PaymentIntentMapper.class);
        PaymentChannelRegistry channels = mock(PaymentChannelRegistry.class);
        PaymentChannelAttemptMapper attempts = mock(PaymentChannelAttemptMapper.class);
        PaymentCreditService credits = mock(PaymentCreditService.class);
        PaymentProviderAdapter adapter = mock(PaymentProviderAdapter.class);
        PaymentIntent pending = pendingIntent();
        Instant now = Instant.parse("2026-12-11T00:00:00Z");
        UUID attemptId = UUID.randomUUID();
        PaymentChannelProfile profile = barcodeProfile();
        when(mapper.findById(pending.paymentId())).thenReturn(pending);
        when(channels.requireEnabled(profile.channelId())).thenReturn(profile);
        when(channels.requireAdapter(profile)).thenReturn(adapter);
        when(attempts.begin(eq(pending.paymentId()), eq("PAYMENT_QUERY"), eq(pending.merchantOrderNo()), any()))
                .thenReturn(attemptId);
        when(adapter.query(profile, pending)).thenThrow(new IllegalStateException("provider timeout"));
        PaymentIntentService service = new PaymentIntentService(mapper, channels, attempts, credits,
                Clock.fixed(now, ZoneOffset.UTC));

        PaymentIntent result = service.queryProviderState(pending.paymentId());

        assertThat(result.platformStatus()).isEqualTo(PaymentPlatformStatus.PENDING);
        verify(attempts).complete(attemptId, "UNKNOWN", null, null, "PROVIDER_QUERY_UNKNOWN", now);
        verify(credits, never()).submit(any());
        verify(mapper, never()).updateChannelOutcome(any(), any(), any(), any(), any(), any());
    }

    @Test
    void refreshesPrecreateQrUsingTheOriginalMerchantOrderNumber() {
        PaymentIntentMapper mapper = mock(PaymentIntentMapper.class);
        PaymentChannelRegistry channels = mock(PaymentChannelRegistry.class);
        PaymentChannelAttemptMapper attempts = mock(PaymentChannelAttemptMapper.class);
        PaymentCreditService credits = mock(PaymentCreditService.class);
        PaymentProviderAdapter adapter = mock(PaymentProviderAdapter.class);
        PaymentIntent original = new PaymentIntent(UUID.randomUUID(), "operation-qr-retry", UUID.randomUUID(),
                new BigDecimal("123.45"), PaymentCreditCurrency.CNY, "ALIPAY_DEV", "merchant-order-qr-retry",
                null, PaymentPlatformStatus.UNKNOWN, PaymentChannelStatus.UNKNOWN, PaymentAccountStatus.NOT_SUBMITTED,
                PaymentRefundStatus.NOT_REQUESTED, PaymentClearingStatus.UNMATCHED, null, "CHANNEL_OUTCOME_UNKNOWN",
                "a".repeat(64), Instant.parse("2026-12-11T00:05:00Z"), Instant.parse("2026-12-11T00:00:00Z"),
                Instant.parse("2026-12-11T00:00:00Z"));
        PaymentChannelProfile profile = precreateProfile();
        Instant now = Instant.parse("2026-12-11T00:00:05Z");
        String qrPayload = "https://qr.alipay.com/recovered";
        when(mapper.findById(original.paymentId())).thenReturn(original);
        when(channels.requireEnabled(profile.channelId())).thenReturn(profile);
        when(channels.requireAdapter(profile)).thenReturn(adapter);
        when(attempts.begin(eq(original.paymentId()), eq("PAYMENT_QUERY"), eq(original.merchantOrderNo()), any()))
                .thenReturn(UUID.randomUUID());
        when(attempts.begin(eq(original.paymentId()), eq("PAYMENT_CREATE_RETRY"),
                eq(original.merchantOrderNo()), eq(now))).thenReturn(UUID.randomUUID());
        when(adapter.query(profile, original)).thenReturn(new PaymentProviderAdapter.ProviderPaymentResult(
                null, "PRECREATE_WAITING_FOR_SCAN", PaymentProviderOutcome.PENDING, "c".repeat(64)));
        when(adapter.create(profile, original, null)).thenReturn(new PaymentProviderAdapter.ProviderPaymentResult(
                null, "10000", PaymentProviderOutcome.PENDING, "b".repeat(64), qrPayload));
        PaymentIntentService service = new PaymentIntentService(mapper, channels, attempts, credits,
                Clock.fixed(now, ZoneOffset.UTC));

        service.refreshPrecreatePayload(original.paymentId());

        verify(attempts).begin(original.paymentId(), "PAYMENT_CREATE_RETRY", original.merchantOrderNo(), now);
        verify(adapter).query(profile, original);
        verify(adapter).create(profile, original, null);
        verify(mapper).updatePaymentPayload(original.paymentId(), qrPayload, now);
        verify(mapper).updateChannelOutcome(original.paymentId(), null, PaymentPlatformStatus.PENDING,
                PaymentChannelStatus.ACCEPTED, "10000", now);
    }

    @Test
    void rejectsMissingBarcodeCodesBeforePersisting() {
        PaymentIntentMapper mapper = mock(PaymentIntentMapper.class);
        PaymentChannelRegistry channels = mock(PaymentChannelRegistry.class);
        PaymentChannelProfile profile = barcodeProfile();
        when(channels.requireEnabled(profile.channelId())).thenReturn(profile);
        when(channels.requireAdapter(profile)).thenReturn(mock(PaymentProviderAdapter.class));
        PaymentIntentService service = new PaymentIntentService(mapper, channels,
                mock(PaymentChannelAttemptMapper.class), mock(PaymentCreditService.class),
                Clock.fixed(Instant.parse("2026-12-11T00:00:00Z"), ZoneOffset.UTC));

        assertThatThrownBy(() -> service.create(barcodeRequest("1.23", null)))
                .isInstanceOf(BizException.class).hasMessageContaining("buyer auth code");
        verify(mapper, never()).insert(any(), any(), any(), any());
    }

    @Test
    void persistsTheProviderQrPayloadForPrecreatePayments() {
        PaymentIntentMapper mapper = mock(PaymentIntentMapper.class);
        PaymentChannelRegistry channels = mock(PaymentChannelRegistry.class);
        PaymentChannelAttemptMapper attempts = mock(PaymentChannelAttemptMapper.class);
        PaymentProviderAdapter adapter = mock(PaymentProviderAdapter.class);
        PaymentChannelProfile profile = profile();
        PaymentIntent payment = intent();
        Instant now = Instant.parse("2026-12-11T00:00:00Z");
        String qrCode = "https://qr.alipay.com/sandbox-order";
        when(mapper.claimSubmission(payment.paymentId(), now)).thenReturn(true);
        when(mapper.findById(payment.paymentId())).thenReturn(payment);
        when(channels.requireEnabled(profile.channelId())).thenReturn(profile);
        when(channels.requireAdapter(profile)).thenReturn(adapter);
        when(attempts.begin(eq(payment.paymentId()), eq("PAYMENT_CREATE"), eq(payment.merchantOrderNo()), any()))
                .thenReturn(UUID.randomUUID());
        when(adapter.create(profile, payment, null)).thenReturn(new PaymentProviderAdapter.ProviderPaymentResult(
                null, "10000", PaymentProviderOutcome.PENDING, "a".repeat(64), qrCode));
        PaymentIntentService service = new PaymentIntentService(mapper, channels, attempts,
                mock(PaymentCreditService.class), Clock.fixed(now, ZoneOffset.UTC));

        service.submitIfCreated(payment);

        verify(mapper).updatePaymentPayload(payment.paymentId(), qrCode, now);
        verify(mapper, never()).updateAccountOutcome(eq(payment.paymentId()), any(), any(), any(), any());
    }

    @Test
    void rechecksAndSettlesAProviderSystemErrorPreviouslyMarkedFailed() {
        PaymentIntentMapper mapper = mock(PaymentIntentMapper.class);
        PaymentChannelRegistry channels = mock(PaymentChannelRegistry.class);
        PaymentChannelAttemptMapper attempts = mock(PaymentChannelAttemptMapper.class);
        PaymentCreditService credits = mock(PaymentCreditService.class);
        PaymentProviderAdapter adapter = mock(PaymentProviderAdapter.class);
        PaymentChannelProfile profile = profile();
        PaymentIntent payment = failedIntent("aop.ACQ.SYSTEM_ERROR");
        Instant now = Instant.parse("2026-12-11T00:00:00Z");
        when(mapper.findById(payment.paymentId())).thenReturn(payment);
        when(channels.requireEnabled(profile.channelId())).thenReturn(profile);
        when(channels.requireAdapter(profile)).thenReturn(adapter);
        when(attempts.begin(eq(payment.paymentId()), eq("PAYMENT_QUERY"), eq(payment.merchantOrderNo()), any()))
                .thenReturn(UUID.randomUUID());
        when(adapter.query(profile, payment)).thenReturn(new PaymentProviderAdapter.ProviderPaymentResult(
                "provider-order-1", "10000", PaymentProviderOutcome.SUCCEEDED, "a".repeat(64)));
        when(credits.submit(any())).thenReturn(new PaymentCredit(payment.operationId(), payment.accountId(),
                payment.amount(), payment.currency(), "PAYMENT_CHANNEL", "PAYMENT_INTENT:" + payment.paymentId(),
                PaymentCredit.State.COMPLETED, UUID.randomUUID(), "COMPLETED"));
        PaymentIntentService service = new PaymentIntentService(mapper, channels, attempts, credits,
                Clock.fixed(now, ZoneOffset.UTC));

        service.queryProviderState(payment.paymentId());

        verify(adapter).query(profile, payment);
        verify(mapper).updateChannelOutcome(payment.paymentId(), "provider-order-1", PaymentPlatformStatus.SUCCEEDED,
                PaymentChannelStatus.SUCCEEDED, "10000", now);
        verify(credits).submit(any());
    }

    @Test
    void closesPendingProviderPaymentAndRecordsTheCloseAttempt() {
        PaymentIntentMapper mapper = mock(PaymentIntentMapper.class);
        PaymentChannelRegistry channels = mock(PaymentChannelRegistry.class);
        PaymentChannelAttemptMapper attempts = mock(PaymentChannelAttemptMapper.class);
        PaymentProviderAdapter adapter = mock(PaymentProviderAdapter.class);
        PaymentChannelProfile profile = barcodeProfile();
        PaymentIntent payment = pendingIntent();
        Instant now = Instant.parse("2026-12-11T00:00:00Z");
        when(mapper.findById(payment.paymentId())).thenReturn(payment);
        when(channels.requireEnabled(profile.channelId())).thenReturn(profile);
        when(channels.requireAdapter(profile)).thenReturn(adapter);
        UUID attemptId = UUID.randomUUID();
        when(attempts.begin(eq(payment.paymentId()), eq("PAYMENT_CLOSE"), eq(payment.merchantOrderNo()), any()))
                .thenReturn(attemptId);
        when(adapter.close(profile, payment)).thenReturn(new PaymentProviderAdapter.ProviderPaymentResult(
                null, "10000", PaymentProviderOutcome.CLOSED, "a".repeat(64)));
        PaymentIntentService service = new PaymentIntentService(mapper, channels, attempts,
                mock(PaymentCreditService.class), Clock.fixed(now, ZoneOffset.UTC));

        service.close(payment.paymentId());

        verify(adapter).close(profile, payment);
        verify(attempts).complete(attemptId, "CLOSED", "10000", "a".repeat(64), null, now);
        verify(mapper).updateChannelOutcome(payment.paymentId(), null, PaymentPlatformStatus.CLOSED,
                PaymentChannelStatus.CLOSED, "10000", now);
    }

    @Test
    void keepsPaymentPendingWhenProviderDefinitelyRejectsClose() {
        PaymentIntentMapper mapper = mock(PaymentIntentMapper.class);
        PaymentChannelRegistry channels = mock(PaymentChannelRegistry.class);
        PaymentChannelAttemptMapper attempts = mock(PaymentChannelAttemptMapper.class);
        PaymentProviderAdapter adapter = mock(PaymentProviderAdapter.class);
        PaymentChannelProfile profile = barcodeProfile();
        PaymentIntent payment = pendingIntent();
        Instant now = Instant.parse("2026-12-11T00:00:00Z");
        UUID attemptId = UUID.randomUUID();
        when(mapper.findById(payment.paymentId())).thenReturn(payment);
        when(channels.requireEnabled(profile.channelId())).thenReturn(profile);
        when(channels.requireAdapter(profile)).thenReturn(adapter);
        when(attempts.begin(eq(payment.paymentId()), eq("PAYMENT_CLOSE"), eq(payment.merchantOrderNo()), any()))
                .thenReturn(attemptId);
        when(adapter.close(profile, payment)).thenReturn(new PaymentProviderAdapter.ProviderPaymentResult(
                null, "ACQ.INVALID_PARAMETER", PaymentProviderOutcome.FAILED, "b".repeat(64)));
        PaymentIntentService service = new PaymentIntentService(mapper, channels, attempts,
                mock(PaymentCreditService.class), Clock.fixed(now, ZoneOffset.UTC));

        assertThatThrownBy(() -> service.close(payment.paymentId())).isInstanceOf(BizException.class)
                .hasMessageContaining("provider did not close");

        verify(attempts).complete(attemptId, "FAILED", "ACQ.INVALID_PARAMETER", "b".repeat(64), null, now);
        verify(mapper, never()).updateChannelOutcome(any(), any(), any(), any(), any(), any());
    }

    @Test
    void rejectsCloseForAlreadySucceededPaymentWithoutCallingProvider() {
        PaymentIntentMapper mapper = mock(PaymentIntentMapper.class);
        PaymentChannelRegistry channels = mock(PaymentChannelRegistry.class);
        PaymentProviderAdapter adapter = mock(PaymentProviderAdapter.class);
        PaymentChannelProfile profile = barcodeProfile();
        PaymentIntent payment = intent();
        PaymentIntent succeeded = new PaymentIntent(payment.paymentId(), payment.operationId(), payment.accountId(),
                payment.amount(), payment.currency(), payment.channelId(), payment.merchantOrderNo(),
                "provider-trade-1", PaymentPlatformStatus.SUCCEEDED, PaymentChannelStatus.SUCCEEDED,
                payment.accountStatus(), payment.refundStatus(), payment.clearingStatus(), payment.accountJournalId(),
                payment.failureCode(), payment.requestDigest(), payment.expiresAt(), payment.createdAt(),
                payment.updatedAt());
        when(mapper.findById(payment.paymentId())).thenReturn(succeeded);
        PaymentIntentService service = new PaymentIntentService(mapper, channels,
                mock(PaymentChannelAttemptMapper.class), mock(PaymentCreditService.class),
                Clock.fixed(Instant.parse("2026-12-11T00:00:00Z"), ZoneOffset.UTC));

        assertThatThrownBy(() -> service.close(payment.paymentId())).isInstanceOf(BizException.class)
                .hasMessageContaining("Only pending or unknown payments");
        verify(channels, never()).requireAdapter(profile);
        verify(adapter, never()).close(any(), any());
    }

    private static PaymentIntentDTO request() {
        return new PaymentIntentDTO("operation-1", UUID.randomUUID(), "0.01", PaymentCreditCurrency.CNY,
                "ALIPAY_DEV", "merchant-order-1", Instant.parse("2026-12-11T00:05:00Z"));
    }

    private static PaymentChannelProfile profile() {
        return new PaymentChannelProfile("ALIPAY_DEV", com.onecard.payment.api.dto.PaymentProvider.ALIPAY,
                "TEST_PRODUCT", com.onecard.payment.api.dto.PaymentEnvironment.SANDBOX, "https://sandbox.example.test",
                "merchant-ref", "sign-key-ref", "platform-cert-ref", "/callbacks", "query", "refund",
                "settlement-v1", "0.01", "callback-secret-ref", "PROVIDER", true);
    }

    private static PaymentChannelProfile precreateProfile() {
        return new PaymentChannelProfile("ALIPAY_DEV", com.onecard.payment.api.dto.PaymentProvider.ALIPAY,
                "ALIPAY_PRECREATE", com.onecard.payment.api.dto.PaymentEnvironment.SANDBOX,
                "https://openapi-sandbox.dl.alipaydev.com/gateway.do", "seller", "key-ref", "public-key-ref",
                "/api/payment-adapter/channel/v1/ALIPAY_DEV/callbacks", "QUERY_BY_ORDER_NO",
                "REFUND_BY_REQUEST_NO", "alipay-sandbox-v1", "0.01", "public-key-ref", "PROVIDER", true,
                "https://tunnel.example.net/api/payment-adapter/channel/v1/ALIPAY_DEV/callbacks");
    }

    private static PaymentChannelProfile barcodeProfile() {
        return new PaymentChannelProfile("ALIPAY_DEV", com.onecard.payment.api.dto.PaymentProvider.ALIPAY,
                "ALIPAY_BARCODE", com.onecard.payment.api.dto.PaymentEnvironment.SANDBOX,
                "https://openapi-sandbox.dl.alipaydev.com/gateway.do", "seller", "key-ref", "public-key-ref",
                "/api/payment-adapter/channel/v1/ALIPAY_DEV/callbacks", "QUERY_BY_ORDER_NO",
                "REFUND_BY_REQUEST_NO", "alipay-sandbox-v1", "0.01", "public-key-ref", "PROVIDER", true,
                "https://tunnel.example.net/api/payment-adapter/channel/v1/ALIPAY_DEV/callbacks");
    }

    private static PaymentIntentDTO barcodeRequest(String amount, String paymentAuthCode) {
        return new PaymentIntentDTO("operation-1", UUID.randomUUID(), amount, PaymentCreditCurrency.CNY,
                "ALIPAY_DEV", "merchant-order-1", Instant.parse("2026-12-11T00:05:00Z"), paymentAuthCode);
    }

    private static PaymentIntent intent() {
        return new PaymentIntent(UUID.randomUUID(), "operation-1", UUID.randomUUID(), new BigDecimal("0.01"),
                PaymentCreditCurrency.CNY, "ALIPAY_DEV", "merchant-order-1", null, PaymentPlatformStatus.SUBMITTING,
                PaymentChannelStatus.NOT_SUBMITTED, PaymentAccountStatus.NOT_SUBMITTED,
                PaymentRefundStatus.NOT_REQUESTED, PaymentClearingStatus.UNMATCHED, null, null, "a".repeat(64),
                Instant.parse("2026-12-11T00:05:00Z"), Instant.parse("2026-12-11T00:00:00Z"),
                Instant.parse("2026-12-11T00:00:00Z"));
    }

    private static PaymentIntent failedIntent(String failureCode) {
        PaymentIntent value = intent();
        return new PaymentIntent(value.paymentId(), value.operationId(), value.accountId(), value.amount(),
                value.currency(), value.channelId(), value.merchantOrderNo(), null, PaymentPlatformStatus.FAILED,
                PaymentChannelStatus.FAILED, PaymentAccountStatus.NOT_SUBMITTED, value.refundStatus(),
                value.clearingStatus(), null, failureCode, value.requestDigest(), value.expiresAt(),
                value.createdAt(), value.updatedAt());
    }

    private static PaymentIntent pendingIntent() {
        PaymentIntent value = intent();
        return new PaymentIntent(value.paymentId(), value.operationId(), value.accountId(), value.amount(),
                value.currency(), value.channelId(), value.merchantOrderNo(), null, PaymentPlatformStatus.PENDING,
                PaymentChannelStatus.ACCEPTED, value.accountStatus(), value.refundStatus(), value.clearingStatus(),
                null, null, value.requestDigest(), value.expiresAt(), value.createdAt(), value.updatedAt());
    }
}
