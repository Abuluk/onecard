package com.onecard.payment.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.AccountOperationType;
import com.onecard.account.api.dto.AccountOperationVO;
import com.onecard.account.api.dto.ClosureRefundLimitVO;
import com.onecard.account.api.dto.ClosureRefundPreparationVO;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.OperationStatus;
import com.onecard.common.result.Result;
import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentChannelStatus;
import com.onecard.payment.api.dto.PaymentClearingStatus;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.api.dto.PaymentEnvironment;
import com.onecard.payment.api.dto.PaymentPlatformStatus;
import com.onecard.payment.api.dto.PaymentProvider;
import com.onecard.payment.api.dto.PaymentProviderOutcome;
import com.onecard.payment.api.dto.PaymentRefundDTO;
import com.onecard.payment.api.dto.PaymentRefundStatus;
import com.onecard.payment.config.PaymentChannelProfile;
import com.onecard.payment.config.PaymentChannelRegistry;
import com.onecard.payment.config.PaymentBusinessMetrics;
import com.onecard.payment.entity.PaymentIntent;
import com.onecard.payment.entity.PaymentRefund;
import com.onecard.payment.mapper.PaymentChannelAttemptMapper;
import com.onecard.payment.mapper.PaymentIntentMapper;
import com.onecard.payment.mapper.PaymentRefundMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentRefundServiceTest {
    @Test
    void sendsExactlyTheHeldUnusedAmountToTheOriginalPaymentProvider() {
        var payment = payment("100.00");
        var refunds = mock(PaymentRefundMapper.class);
        var payments = mock(PaymentIntentMapper.class);
        var channels = mock(PaymentChannelRegistry.class);
        var attempts = mock(PaymentChannelAttemptMapper.class);
        var account = mock(AccountServiceClient.class);
        var adapter = mock(PaymentProviderAdapter.class);
        var profile = profile();
        var service = service(refunds, payments, channels, attempts, account, null);
        Instant now = Instant.parse("2026-12-11T00:00:00Z");
        var refund = new PaymentRefund(UUID.randomUUID(), payment.paymentId(), "closure-partial",
                new BigDecimal("65.00"), PaymentCreditCurrency.CNY, PaymentRefundStatus.REFUND_REQUESTED,
                PaymentAccountStatus.NOT_SUBMITTED, null, null, "Closure", now, now, true);
        var hold = new com.onecard.account.api.dto.PrepareClosureRefundDTO(payment.paymentId(),
                PaymentRefundService.accountReversalOperationId(refund), payment.operationId(), "65.00");
        when(payments.findById(payment.paymentId())).thenReturn(payment);
        when(channels.requireEnabled(payment.channelId())).thenReturn(profile);
        when(channels.requireAdapter(profile)).thenReturn(adapter);
        when(account.prepareClosureRefund(payment.accountId(), hold))
                .thenReturn(Result.success(new ClosureRefundPreparationVO(true, null)));
        when(refunds.claimProviderAttempt(eq(refund.refundId()), eq(PaymentRefundStatus.REFUND_REQUESTED), any(), any())).thenReturn(true);
        when(adapter.refund(profile, payment, refund.refundRequestNo(), new BigDecimal("65.00")))
                .thenReturn(new PaymentProviderAdapter.ProviderPaymentResult(null, null, PaymentProviderOutcome.UNKNOWN, null));
        when(refunds.find(refund.refundId())).thenReturn(refund);

        service.submitProviderRefund(refund, false);

        var order = org.mockito.Mockito.inOrder(account, adapter);
        order.verify(account).prepareClosureRefund(payment.accountId(), hold);
        order.verify(adapter).refund(profile, payment, refund.refundRequestNo(), new BigDecimal("65.00"));
        verify(account, never()).releaseClosureRefund(any(), any());
        verify(account, never()).reverseCredit(any());
    }

    @Test
    void closureQuoteUsesUnusedFundsAndRejectsFullOriginalAmountBeforeCallingProvider() {
        var payment = payment("100.00");
        var refunds = mock(PaymentRefundMapper.class);
        var payments = mock(PaymentIntentMapper.class);
        var channels = mock(PaymentChannelRegistry.class);
        var attempts = mock(PaymentChannelAttemptMapper.class);
        var account = mock(AccountServiceClient.class);
        var adapter = mock(PaymentProviderAdapter.class);
        var profile = profile();
        var service = service(refunds, payments, channels, attempts, account, null);
        when(payments.findById(payment.paymentId())).thenReturn(payment);
        when(refunds.totalRequested(payment.paymentId())).thenReturn(BigDecimal.ZERO);
        when(account.getClosureRefundLimit(payment.accountId(), payment.paymentId()))
                .thenReturn(Result.success(new ClosureRefundLimitVO("65.00", "65.00", false, false)));
        assertThat(service.closureQuote(payment.paymentId()).refundableAmount()).isEqualTo("65.00");

        UUID id = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-11T00:00:00Z");
        var requested = new PaymentRefund(id, payment.paymentId(), "closure-test", new BigDecimal("100.00"),
                PaymentCreditCurrency.CNY, PaymentRefundStatus.REFUND_REQUESTED, PaymentAccountStatus.NOT_SUBMITTED,
                null, null, "Closure", now, now, true);
        var rejected = new PaymentRefund(id, payment.paymentId(), "closure-test", new BigDecimal("100.00"),
                PaymentCreditCurrency.CNY, PaymentRefundStatus.REFUND_FAILED, PaymentAccountStatus.NOT_SUBMITTED,
                null, "CLOSURE_REFUND_EXCEEDS_UNUSED", "Closure", now, now, true);
        when(channels.requireEnabled(payment.channelId())).thenReturn(profile);
        when(channels.requireAdapter(profile)).thenReturn(adapter);
        when(account.prepareClosureRefund(eq(payment.accountId()), any())).thenReturn(Result.success(
                new ClosureRefundPreparationVO(false, "CLOSURE_REFUND_EXCEEDS_UNUSED")));
        when(refunds.find(id)).thenReturn(rejected);
        assertThat(service.submitProviderRefund(requested, false).failureCode()).isEqualTo("CLOSURE_REFUND_EXCEEDS_UNUSED");
        verify(adapter, never()).refund(any(), any(), any(), any());
        verify(account, never()).reverseCredit(any());
    }

    @Test
    void rejectsPartialRefundThatWouldExceedTheOriginalPaymentBeforeCallingAlipay() {
        PaymentIntent payment = payment();
        PaymentRefundDTO request = new PaymentRefundDTO(UUID.randomUUID(), payment.paymentId(), "refund-request-2",
                "0.01", PaymentCreditCurrency.CNY, "Sandbox partial refund");
        PaymentRefundMapper refunds = mock(PaymentRefundMapper.class);
        PaymentIntentMapper payments = mock(PaymentIntentMapper.class);
        PaymentChannelRegistry channels = mock(PaymentChannelRegistry.class);
        PaymentChannelAttemptMapper attempts = mock(PaymentChannelAttemptMapper.class);
        PaymentChannelProfile profile = profile();
        when(refunds.find(request.refundId())).thenReturn(null);
        when(refunds.findByRequest(payment.paymentId(), request.refundRequestNo())).thenReturn(null);
        when(refunds.totalRequested(payment.paymentId())).thenReturn(new BigDecimal("0.01"));
        when(payments.findForUpdate(payment.paymentId())).thenReturn(payment);
        when(channels.requireEnabled(payment.channelId())).thenReturn(profile);
        PaymentProviderAdapter adapter = mock(PaymentProviderAdapter.class);
        when(channels.requireAdapter(profile)).thenReturn(adapter);
        PaymentRefundService service = service(refunds, payments, channels, attempts, mock(AccountServiceClient.class),
                null);

        assertThatThrownBy(() -> service.create(request)).isInstanceOf(com.onecard.common.exception.BizException.class)
                .hasMessageContaining("Cumulative refund amount exceeds");

        verify(refunds, never()).insert(any(), any());
        verify(adapter, never()).refund(any(), any(), any(), any());
    }

    @Test
    void keepsAnUnknownProviderRefundPendingWithoutReversingTheAccountCredit() {
        UUID refundId = UUID.randomUUID();
        PaymentIntent payment = payment();
        PaymentRefundDTO request = new PaymentRefundDTO(refundId, payment.paymentId(), "refund-request-3", "0.01",
                PaymentCreditCurrency.CNY, "Sandbox refund with uncertain result");
        PaymentRefund registered = refund(request, PaymentRefundStatus.REFUND_REQUESTED,
                PaymentAccountStatus.NOT_SUBMITTED, null);
        PaymentRefund unknown = refund(request, PaymentRefundStatus.REFUND_UNKNOWN,
                PaymentAccountStatus.UNKNOWN, null);
        PaymentRefundMapper refunds = mock(PaymentRefundMapper.class);
        PaymentIntentMapper payments = mock(PaymentIntentMapper.class);
        PaymentChannelRegistry channels = mock(PaymentChannelRegistry.class);
        PaymentChannelAttemptMapper attempts = mock(PaymentChannelAttemptMapper.class);
        AccountServiceClient account = mock(AccountServiceClient.class);
        PaymentChannelProfile profile = profile();
        PaymentProviderAdapter adapter = mock(PaymentProviderAdapter.class);
        when(refunds.find(refundId)).thenReturn(null, registered, unknown);
        when(refunds.findByRequest(payment.paymentId(), request.refundRequestNo())).thenReturn(null);
        when(refunds.totalRequested(payment.paymentId())).thenReturn(BigDecimal.ZERO);
        when(refunds.aggregateStatus(payment.paymentId(), payment.amount())).thenReturn(PaymentRefundStatus.REFUND_UNKNOWN);
        when(refunds.claimProviderAttempt(eq(refundId), eq(PaymentRefundStatus.REFUND_REQUESTED), any(), any()))
                .thenReturn(true);
        when(payments.findForUpdate(payment.paymentId())).thenReturn(payment);
        when(payments.findById(payment.paymentId())).thenReturn(payment);
        when(channels.requireEnabled(payment.channelId())).thenReturn(profile);
        when(channels.requireAdapter(profile)).thenReturn(adapter);
        when(attempts.begin(eq(payment.paymentId()), eq("REFUND_CREATE"), eq(request.refundRequestNo()), any()))
                .thenReturn(UUID.randomUUID());
        when(adapter.refund(profile, payment, request.refundRequestNo(), new BigDecimal("0.01")))
                .thenReturn(new PaymentProviderAdapter.ProviderPaymentResult(null, "TIMEOUT",
                        PaymentProviderOutcome.UNKNOWN, "b".repeat(64)));
        PaymentRefundService service = service(refunds, payments, channels, attempts, account, null);

        PaymentRefund result = service.create(request);

        assertThat(result.refundStatus()).isEqualTo(PaymentRefundStatus.REFUND_UNKNOWN);
        verify(account, never()).reverseCredit(any());
        verify(adapter).refund(profile, payment, request.refundRequestNo(), new BigDecimal("0.01"));
    }

    @Test
    void rechecksTheSameRefundRequestWhenAProviderQueryPreviouslyMarkedItFailed() {
        UUID refundId = UUID.randomUUID();
        UUID journalId = UUID.randomUUID();
        PaymentIntent payment = payment();
        PaymentRefundDTO request = new PaymentRefundDTO(refundId, payment.paymentId(), "refund-request-recheck",
                "0.01", PaymentCreditCurrency.CNY, "Recheck an uncertain sandbox refund");
        PaymentRefund failed = refund(request, PaymentRefundStatus.REFUND_FAILED,
                PaymentAccountStatus.NOT_SUBMITTED, null);
        PaymentRefund reversed = refund(request, PaymentRefundStatus.REVERSED,
                PaymentAccountStatus.POSTED, null);
        PaymentRefundMapper refunds = mock(PaymentRefundMapper.class);
        PaymentIntentMapper payments = mock(PaymentIntentMapper.class);
        PaymentChannelRegistry channels = mock(PaymentChannelRegistry.class);
        PaymentChannelAttemptMapper attempts = mock(PaymentChannelAttemptMapper.class);
        AccountServiceClient account = mock(AccountServiceClient.class);
        PaymentChannelProfile profile = profile();
        PaymentProviderAdapter adapter = mock(PaymentProviderAdapter.class);
        when(refunds.find(refundId)).thenReturn(failed, reversed);
        when(payments.findById(payment.paymentId())).thenReturn(payment);
        when(channels.requireEnabled(payment.channelId())).thenReturn(profile);
        when(channels.requireAdapter(profile)).thenReturn(adapter);
        when(refunds.claimProviderAttempt(eq(refundId), eq(PaymentRefundStatus.REFUND_FAILED), any(), any()))
                .thenReturn(true);
        when(attempts.begin(eq(payment.paymentId()), eq("REFUND_QUERY"), eq(request.refundRequestNo()), any()))
                .thenReturn(UUID.randomUUID());
        when(adapter.queryRefund(profile, payment, failed)).thenReturn(new PaymentProviderAdapter.ProviderPaymentResult(
                null, "10000", PaymentProviderOutcome.SUCCEEDED, "d".repeat(64)));
        when(account.reverseCredit(any())).thenReturn(Result.success(new AccountOperationVO(
                PaymentRefundService.accountReversalOperationId(failed), payment.accountId(),
                AccountOperationType.CREDIT_REVERSAL, OperationStatus.POSTED, "0.01", CurrencyCode.CNY, journalId)));

        PaymentRefundService service = service(refunds, payments, channels, attempts, account, null);

        PaymentRefund result = service.create(request);

        assertThat(result.refundStatus()).isEqualTo(PaymentRefundStatus.REVERSED);
        assertThat(result.accountStatus()).isEqualTo(PaymentAccountStatus.POSTED);
        verify(adapter).queryRefund(profile, payment, failed);
        verify(adapter, never()).refund(any(), any(), any(), any());
        verify(account).reverseCredit(any());
    }

    @Test
    void postsTheExactPartialRefundAmountAfterProviderSuccess() {
        UUID refundId = UUID.randomUUID();
        UUID journalId = UUID.randomUUID();
        PaymentIntent payment = payment("1.00");
        PaymentRefundDTO request = new PaymentRefundDTO(refundId, payment.paymentId(), "refund-request-partial",
                "0.40", PaymentCreditCurrency.CNY, "Sandbox partial refund");
        PaymentRefund registered = refund(request, PaymentRefundStatus.REFUND_REQUESTED,
                PaymentAccountStatus.NOT_SUBMITTED, null);
        PaymentRefund reversed = refund(request, PaymentRefundStatus.REVERSED, PaymentAccountStatus.POSTED, null);
        PaymentRefundMapper refunds = mock(PaymentRefundMapper.class);
        PaymentIntentMapper payments = mock(PaymentIntentMapper.class);
        PaymentChannelRegistry channels = mock(PaymentChannelRegistry.class);
        PaymentChannelAttemptMapper attempts = mock(PaymentChannelAttemptMapper.class);
        AccountServiceClient account = mock(AccountServiceClient.class);
        PaymentChannelProfile profile = profile();
        PaymentProviderAdapter adapter = mock(PaymentProviderAdapter.class);
        when(refunds.find(refundId)).thenReturn(null, registered, reversed);
        when(refunds.findByRequest(payment.paymentId(), request.refundRequestNo())).thenReturn(null);
        when(refunds.totalRequested(payment.paymentId())).thenReturn(BigDecimal.ZERO);
        when(refunds.aggregateStatus(payment.paymentId(), payment.amount()))
                .thenReturn(PaymentRefundStatus.REFUND_SUCCEEDED);
        when(payments.findForUpdate(payment.paymentId())).thenReturn(payment);
        when(payments.findById(payment.paymentId())).thenReturn(payment);
        when(channels.requireEnabled(payment.channelId())).thenReturn(profile);
        when(channels.requireAdapter(profile)).thenReturn(adapter);
        when(refunds.claimProviderAttempt(eq(refundId), eq(PaymentRefundStatus.REFUND_REQUESTED), any(), any()))
                .thenReturn(true);
        when(attempts.begin(eq(payment.paymentId()), eq("REFUND_CREATE"), eq(request.refundRequestNo()), any()))
                .thenReturn(UUID.randomUUID());
        when(adapter.refund(profile, payment, request.refundRequestNo(), new BigDecimal("0.40")))
                .thenReturn(new PaymentProviderAdapter.ProviderPaymentResult(null, "10000",
                        PaymentProviderOutcome.SUCCEEDED, "c".repeat(64)));
        when(account.reverseCredit(any())).thenReturn(Result.success(new AccountOperationVO(
                PaymentRefundService.accountReversalOperationId(registered), payment.accountId(),
                AccountOperationType.CREDIT_REVERSAL, OperationStatus.POSTED, "0.40", CurrencyCode.CNY, journalId)));
        PaymentRefundService service = service(refunds, payments, channels, attempts, account, null);

        PaymentRefund result = service.create(request);

        assertThat(result.refundStatus()).isEqualTo(PaymentRefundStatus.REVERSED);
        assertThat(result.amount()).isEqualByComparingTo("0.40");
        verify(adapter).refund(profile, payment, request.refundRequestNo(), new BigDecimal("0.40"));
        verify(account).reverseCredit(org.mockito.ArgumentMatchers.argThat(reversal ->
                reversal.amount().equals("0.40") && reversal.originalOperationId().equals(payment.operationId())));
        verify(payments).updateRefundStatus(payment.paymentId(), PaymentRefundStatus.REFUND_SUCCEEDED,
                Instant.parse("2026-12-11T00:00:00Z"));
    }

    @Test
    void fullRefundReversesTheAccountCreditAndAnIdenticalRetryDoesNotCallAlipayAgain() {
        UUID refundId = UUID.fromString("550e8400-e29b-41d4-a716-446655440011");
        UUID journalId = UUID.fromString("550e8400-e29b-41d4-a716-446655440012");
        PaymentIntent payment = payment();
        PaymentRefundDTO request = new PaymentRefundDTO(refundId, payment.paymentId(), "refund-request-1", "0.01",
                PaymentCreditCurrency.CNY, "Sandbox top-up refund");
        PaymentRefund registered = refund(request, PaymentRefundStatus.REFUND_REQUESTED,
                PaymentAccountStatus.NOT_SUBMITTED, null);
        PaymentRefund reversed = refund(request, PaymentRefundStatus.REVERSED, PaymentAccountStatus.POSTED, null);
        PaymentRefundMapper refunds = mock(PaymentRefundMapper.class);
        PaymentIntentMapper payments = mock(PaymentIntentMapper.class);
        PaymentChannelRegistry channels = mock(PaymentChannelRegistry.class);
        PaymentChannelAttemptMapper attempts = mock(PaymentChannelAttemptMapper.class);
        AccountServiceClient account = mock(AccountServiceClient.class);
        PaymentProviderAdapter adapter = mock(PaymentProviderAdapter.class);
        PaymentChannelProfile profile = profile();
        when(refunds.find(refundId)).thenReturn(null, registered, reversed);
        when(refunds.findByRequest(payment.paymentId(), "refund-request-1")).thenReturn(null);
        when(refunds.totalRequested(payment.paymentId())).thenReturn(BigDecimal.ZERO);
        when(refunds.aggregateStatus(payment.paymentId(), payment.amount())).thenReturn(PaymentRefundStatus.REVERSED);
        when(payments.findForUpdate(payment.paymentId())).thenReturn(payment);
        when(payments.findById(payment.paymentId())).thenReturn(payment);
        when(channels.requireEnabled(payment.channelId())).thenReturn(profile);
        when(channels.requireAdapter(profile)).thenReturn(adapter);
        when(refunds.claimProviderAttempt(eq(refundId), eq(PaymentRefundStatus.REFUND_REQUESTED), any(), any()))
                .thenReturn(true);
        when(attempts.begin(eq(payment.paymentId()), eq("REFUND_CREATE"), eq("refund-request-1"), any()))
                .thenReturn(UUID.randomUUID());
        when(adapter.refund(profile, payment, "refund-request-1", new BigDecimal("0.01")))
                .thenReturn(new PaymentProviderAdapter.ProviderPaymentResult(null, "10000",
                        PaymentProviderOutcome.SUCCEEDED, "a".repeat(64)));
        when(account.reverseCredit(any())).thenReturn(Result.success(new AccountOperationVO(
                PaymentRefundService.accountReversalOperationId(registered), payment.accountId(),
                AccountOperationType.CREDIT_REVERSAL, OperationStatus.POSTED, "0.01", CurrencyCode.CNY, journalId)));

        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        PaymentBusinessMetrics businessMetrics = new PaymentBusinessMetrics(meterRegistry);
        PaymentRefundService service = service(refunds, payments, channels, attempts, account, businessMetrics);

        PaymentRefund first = service.create(request);
        PaymentRefund duplicate = service.create(request);

        assertThat(first.refundStatus()).isEqualTo(PaymentRefundStatus.REVERSED);
        assertThat(duplicate.refundStatus()).isEqualTo(PaymentRefundStatus.REVERSED);
        verify(adapter, times(1)).refund(profile, payment, "refund-request-1", new BigDecimal("0.01"));
        verify(account, times(1)).reverseCredit(any());
        verify(account, never()).credit(any());
        verify(payments, times(2)).updateRefundStatus(eq(payment.paymentId()), eq(PaymentRefundStatus.REVERSED), any());
        assertThat(meterRegistry.timer("onecard.payment.refund.convergence.delay", "channel_id",
                payment.channelId(), "result", "reversed").count()).isEqualTo(1);
    }

    private static PaymentRefundService service(PaymentRefundMapper refunds, PaymentIntentMapper payments,
            PaymentChannelRegistry channels, PaymentChannelAttemptMapper attempts, AccountServiceClient account,
            com.onecard.payment.config.PaymentBusinessMetrics businessMetrics) {
        return new PaymentRefundService(refunds, payments, channels, attempts, account,
                new DataSourceTransactionManager(new DriverManagerDataSource(
                        "jdbc:h2:mem:payment_refund_service_test;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "")),
                java.time.Clock.fixed(Instant.parse("2026-12-11T00:00:00Z"), java.time.ZoneOffset.UTC),
                businessMetrics);
    }

    private static PaymentChannelProfile profile() {
        return new PaymentChannelProfile("ALIPAY_PRECREATE_DEV", PaymentProvider.ALIPAY, "ALIPAY_PRECREATE",
                PaymentEnvironment.SANDBOX, "https://openapi-sandbox.dl.alipaydev.com/gateway.do",
                "sandbox-seller", "private-key-ref", "public-key-ref",
                "/api/payment-adapter/channel/v1/ALIPAY_PRECREATE_DEV/callbacks", "QUERY_BY_ORDER_NO",
                "REFUND_BY_REQUEST_NO", "alipay-sandbox-v1", "0.01", "public-key-ref", "PROVIDER", true,
                "https://tunnel.example.net/api/payment-adapter/channel/v1/ALIPAY_PRECREATE_DEV/callbacks");
    }

    private static PaymentIntent payment() {
        return payment("0.01");
    }

    private static PaymentIntent payment(String amount) {
        Instant now = Instant.parse("2026-12-11T00:00:00Z");
        return new PaymentIntent(UUID.fromString("550e8400-e29b-41d4-a716-446655440010"), "operation-1",
                UUID.fromString("550e8400-e29b-41d4-a716-446655440000"), new BigDecimal(amount),
                PaymentCreditCurrency.CNY, "ALIPAY_PRECREATE_DEV", "merchant-order-1", "alipay-trade-1",
                PaymentPlatformStatus.SUCCEEDED, PaymentChannelStatus.SUCCEEDED, PaymentAccountStatus.POSTED,
                PaymentRefundStatus.NOT_REQUESTED, PaymentClearingStatus.UNMATCHED, UUID.randomUUID(), null,
                "a".repeat(64), now.plusSeconds(300), now, now);
    }

    private static PaymentRefund refund(PaymentRefundDTO request, PaymentRefundStatus refundStatus,
            PaymentAccountStatus accountStatus, String channelRefundNo) {
        Instant now = Instant.parse("2026-12-11T00:00:00Z");
        return new PaymentRefund(request.refundId(), request.paymentId(), request.refundRequestNo(),
                new BigDecimal(request.amount()), request.currency(), refundStatus, accountStatus, channelRefundNo,
                null, request.reason(), now, now);
    }
}
