package com.onecard.payment.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.AccountOperationType;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.OperationStatus;
import com.onecard.account.api.dto.PrepareClosureRefundDTO;
import com.onecard.account.api.dto.ReverseCreditFundsDTO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentProviderOutcome;
import com.onecard.payment.api.dto.PaymentProvider;
import com.onecard.payment.api.dto.PaymentRefundDTO;
import com.onecard.payment.api.dto.PaymentRefundStatus;
import com.onecard.payment.config.PaymentChannelProfile;
import com.onecard.payment.config.PaymentChannelRegistry;
import com.onecard.payment.config.PaymentBusinessMetrics;
import com.onecard.payment.entity.PaymentIntent;
import com.onecard.payment.entity.PaymentRefund;
import com.onecard.payment.mapper.PaymentAdminAuditMapper;
import com.onecard.payment.mapper.PaymentChannelAttemptMapper;
import com.onecard.payment.mapper.PaymentIntentMapper;
import com.onecard.payment.mapper.PaymentRefundMapper;
import com.onecard.payment.vo.AdminClosureRefundQuoteVO;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class PaymentRefundService {
    private final PaymentRefundMapper refunds;
    private final PaymentIntentMapper payments;
    private final PaymentChannelRegistry channels;
    private final PaymentChannelAttemptMapper attempts;
    private final AccountServiceClient account;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final PaymentBusinessMetrics businessMetrics;
    private final PaymentAdminAuditMapper audit;

    @Autowired
    public PaymentRefundService(PaymentRefundMapper refunds, PaymentIntentMapper payments,
            PaymentChannelRegistry channels, PaymentChannelAttemptMapper attempts, AccountServiceClient account,
            PlatformTransactionManager transactionManager, PaymentBusinessMetrics businessMetrics,
            PaymentAdminAuditMapper audit) {
        this(refunds, payments, channels, attempts, account, transactionManager, Clock.systemUTC(), businessMetrics, audit);
    }

    PaymentRefundService(PaymentRefundMapper refunds, PaymentIntentMapper payments, PaymentChannelRegistry channels,
            PaymentChannelAttemptMapper attempts, AccountServiceClient account,
            PlatformTransactionManager transactionManager, Clock clock) {
        this(refunds, payments, channels, attempts, account, transactionManager, clock, null, null);
    }

    PaymentRefundService(PaymentRefundMapper refunds, PaymentIntentMapper payments, PaymentChannelRegistry channels,
            PaymentChannelAttemptMapper attempts, AccountServiceClient account,
            PlatformTransactionManager transactionManager, Clock clock, PaymentBusinessMetrics businessMetrics) {
        this(refunds, payments, channels, attempts, account, transactionManager, clock, businessMetrics, null);
    }

    PaymentRefundService(PaymentRefundMapper refunds, PaymentIntentMapper payments, PaymentChannelRegistry channels,
            PaymentChannelAttemptMapper attempts, AccountServiceClient account,
            PlatformTransactionManager transactionManager, Clock clock, PaymentBusinessMetrics businessMetrics,
            PaymentAdminAuditMapper audit) {
        this.refunds = refunds;
        this.payments = payments;
        this.channels = channels;
        this.attempts = attempts;
        this.account = account;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.clock = clock;
        this.businessMetrics = businessMetrics;
        this.audit = audit;
    }

    public PaymentRefund create(PaymentRefundDTO request) {
        return create(request, "service:payment-adapter");
    }

    public PaymentRefund create(PaymentRefundDTO request, String actor) {
        return create(request, actor, false);
    }

    public PaymentRefund createClosureRefund(PaymentRefundDTO request, String actor) {
        return create(request, actor, true);
    }

    public AdminClosureRefundQuoteVO closureQuote(UUID paymentId) {
        PaymentIntent payment = payments.findById(paymentId);
        if (payment == null) throw new BizException("NOT_FOUND", "Payment intent was not found");
        var result = account.getClosureRefundLimit(payment.accountId(), paymentId);
        if (result == null || !"SUCCESS".equals(result.code()) || result.data() == null) {
            throw new BizException("CLOSURE_REFUND_LIMIT_UNAVAILABLE", "Could not confirm unused funds");
        }
        var limit = result.data();
        BigDecimal channel = payment.amount().subtract(refunds.totalRequested(paymentId)).max(new BigDecimal("0.00"));
        boolean posted = isPosted(payment);
        boolean pending = limit.refundInProgress() || refunds.hasPendingRefund(payment.accountId(), false);
        String reason = !posted ? "PAYMENT_NOT_REFUNDABLE" : limit.reserved() ? "ACCOUNT_HAS_RESERVATIONS"
                : pending ? "CLOSURE_REFUND_BLOCKED" : null;
        BigDecimal cap = reason == null ? channel.min(new BigDecimal(limit.availableAmount())) : new BigDecimal("0.00");
        return new AdminClosureRefundQuoteVO(paymentId, payment.merchantOrderNo(), payment.channelId(),
                payment.amount().toPlainString(), limit.unusedAmount(), channel.toPlainString(), cap.toPlainString(),
                payment.currency().name(), reason);
    }

    private PaymentRefund create(PaymentRefundDTO request, String actor, boolean closureRefund) {
        PaymentRefund registered;
        try {
            registered = transactions.execute(status -> register(request, actor, closureRefund));
        } catch (DuplicateKeyException concurrentRetry) {
            registered = refunds.find(request.refundId());
            if (registered == null) registered = refunds.findByRequest(request.paymentId(), request.refundRequestNo());
            if (registered == null) throw concurrentRetry;
            requireSameRequest(registered, request, closureRefund);
        }
        if (registered == null) throw new IllegalStateException("Refund registration returned no durable state");
        if (registered.refundStatus() == PaymentRefundStatus.REFUND_REQUESTED
                || registered.refundStatus() == PaymentRefundStatus.REFUND_PENDING
                || registered.refundStatus() == PaymentRefundStatus.REFUND_SUBMITTED
                || registered.refundStatus() == PaymentRefundStatus.REFUND_UNKNOWN
                || registered.refundStatus() == PaymentRefundStatus.REFUND_SUCCEEDED
                || registered.refundStatus() == PaymentRefundStatus.REFUND_FAILED) {
            return recoverProviderRefund(registered);
        }
        refreshAggregateStatus(request.paymentId());
        return registered;
    }

    private PaymentRefund register(PaymentRefundDTO request, String actor, boolean closureRefund) {
        refunds.lockRegistration();
        PaymentRefund existing = refunds.find(request.refundId());
        if (existing == null) existing = refunds.findByRequest(request.paymentId(), request.refundRequestNo());
        if (existing != null) return requireSameRequest(existing, request, closureRefund);

        PaymentIntent payment = payments.findForUpdate(request.paymentId());
        if (payment == null) throw new BizException("NOT_FOUND", "Payment intent was not found");
        PaymentChannelProfile profile = channels.requireEnabled(payment.channelId());
        channels.requireAdapter(profile);
        if (profile.provider() == PaymentProvider.ALIPAY && request.refundRequestNo().length() > 64) {
            throw new BizException("REFUND_REQUEST_NO_INVALID", "Alipay refund request number cannot exceed 64 characters");
        }
        if (!isPosted(payment)) {
            throw new BizException("PAYMENT_NOT_REFUNDABLE", "Only a posted payment can be refunded");
        }
        if (refunds.hasPendingRefund(payment.accountId(), !closureRefund)) {
            throw new BizException("CLOSURE_REFUND_BLOCKED", "The account has another refund in progress");
        }

        BigDecimal amount = new BigDecimal(request.amount());
        if (request.currency() != payment.currency() || amount.signum() <= 0 || amount.compareTo(payment.amount()) > 0) {
            throw new BizException("REFUND_AMOUNT_INVALID", "Refund amount or currency is invalid");
        }
        if (refunds.totalRequested(request.paymentId()).add(amount).compareTo(payment.amount()) > 0) {
            throw new BizException("REFUND_AMOUNT_EXCEEDED", "Cumulative refund amount exceeds the payment amount");
        }
        if (closureRefund) refunds.insert(request, now(), true);
        else refunds.insert(request, now());
        if (audit != null) {
            audit.record(request.refundRequestNo(), actor, "PAYMENT_REFUND_REQUESTED", "PAYMENT_REFUND",
                    request.refundId().toString(), request.reason(), "ACCEPTED", now());
        }
        return refunds.find(request.refundId());
    }

    public PaymentRefund submitProviderRefund(PaymentRefund refund, boolean query) {
        if (refund.refundStatus() == PaymentRefundStatus.REVERSED) return refund;
        PaymentIntent payment = payments.findById(refund.paymentId());
        if (payment == null) throw new BizException("NOT_FOUND", "Original payment was not found");
        PaymentChannelProfile profile = channels.requireEnabled(payment.channelId());
        PaymentProviderAdapter adapter = channels.requireAdapter(profile);
        PaymentRefundStatus expected = refund.refundStatus();
        if (expected != PaymentRefundStatus.REFUND_REQUESTED && expected != PaymentRefundStatus.REFUND_SUBMITTED
                && expected != PaymentRefundStatus.REFUND_PENDING && expected != PaymentRefundStatus.REFUND_UNKNOWN
                && expected != PaymentRefundStatus.REFUND_FAILED) return refund;

        if (refund.closureRefund() && expected == PaymentRefundStatus.REFUND_REQUESTED) {
            var prepared = account.prepareClosureRefund(payment.accountId(), new PrepareClosureRefundDTO(payment.paymentId(),
                    accountReversalOperationId(refund), payment.operationId(), refund.amount().toPlainString()));
            if (prepared == null || !"SUCCESS".equals(prepared.code()) || prepared.data() == null) return refund;
            if (!prepared.data().prepared()) {
                refunds.rejectClosurePreparation(refund.refundId(), prepared.data().failureCode(), now());
                return get(refund.refundId());
            }
        }

        Instant startedAt = now();
        if (!refunds.claimProviderAttempt(refund.refundId(), expected, startedAt.minusSeconds(30), startedAt)) {
            return get(refund.refundId());
        }
        UUID attemptId = attempts.begin(payment.paymentId(), query ? "REFUND_QUERY" : "REFUND_CREATE",
                refund.refundRequestNo(), startedAt);
        PaymentProviderAdapter.ProviderPaymentResult result;
        try {
            result = query ? adapter.queryRefund(profile, payment, refund)
                    : adapter.refund(profile, payment, refund.refundRequestNo(), refund.amount());
            if (result == null) throw new IllegalStateException("Provider returned no normalized refund result");
        } catch (RuntimeException uncertain) {
            Instant completedAt = now();
            refunds.updateOutcome(refund.refundId(), PaymentRefundStatus.REFUND_UNKNOWN,
                    PaymentAccountStatus.UNKNOWN, null, "CHANNEL_REFUND_OUTCOME_UNKNOWN", completedAt);
            attempts.complete(attemptId, "UNKNOWN", null, null, "PROVIDER_REFUND_OUTCOME_UNKNOWN", completedAt);
            return get(refund.refundId());
        }

        Instant completedAt = now();
        attempts.complete(attemptId, result.outcome().name(), result.providerCode(), result.responseDigest(), null,
                completedAt);
        if (result.outcome() == PaymentProviderOutcome.SUCCEEDED) {
            return reverseAccountCredit(payment, refund, result);
        }
        PaymentRefundStatus next = switch (result.outcome()) {
            case PENDING -> PaymentRefundStatus.REFUND_PENDING;
            case FAILED, CLOSED -> PaymentRefundStatus.REFUND_FAILED;
            case UNKNOWN -> PaymentRefundStatus.REFUND_UNKNOWN;
            case SUCCEEDED -> throw new IllegalStateException("Provider success is handled before the state mapping");
        };
        PaymentAccountStatus accountStatus = result.outcome() == PaymentProviderOutcome.UNKNOWN
                || (refund.closureRefund() && next == PaymentRefundStatus.REFUND_FAILED)
                ? PaymentAccountStatus.UNKNOWN : PaymentAccountStatus.NOT_SUBMITTED;
        refunds.updateOutcome(refund.refundId(), next, accountStatus, result.channelOrderNo(),
                result.providerCode(), completedAt);
        if (businessMetrics != null && next == PaymentRefundStatus.REFUND_FAILED) {
            businessMetrics.recordRefundConvergence(payment.channelId(), "failed",
                    java.time.Duration.between(refund.createdAt(), completedAt));
        }
        return refund.closureRefund() && next == PaymentRefundStatus.REFUND_FAILED
                ? releaseClosureFunds(payment, get(refund.refundId())) : get(refund.refundId());
    }

    private PaymentRefund reverseAccountCredit(PaymentIntent payment, PaymentRefund refund,
            PaymentProviderAdapter.ProviderPaymentResult providerResult) {
        String operationId = accountReversalOperationId(refund);
        Result<com.onecard.account.api.dto.AccountOperationVO> result;
        try {
            result = account.reverseCredit(new ReverseCreditFundsDTO(operationId, payment.accountId(),
                    payment.operationId(), refund.amount().toPlainString(),
                    CurrencyCode.valueOf(refund.currency().name()), refund.closureRefund() ? "ACCOUNT_CLOSURE_REFUND" : "PAYMENT_REFUND",
                    refund.refundRequestNo(),
                    refund.reason()));
        } catch (RuntimeException unresolved) {
            refunds.updateOutcome(refund.refundId(), PaymentRefundStatus.REFUND_SUCCEEDED,
                    PaymentAccountStatus.UNKNOWN, providerResult.channelOrderNo(), "ACCOUNT_OUTCOME_UNKNOWN", now());
            return get(refund.refundId());
        }
        if (result == null || !"SUCCESS".equals(result.code()) || result.data() == null
                || !operationId.equals(result.data().operationId())
                || !payment.accountId().equals(result.data().accountId())
                || result.data().operationType() != AccountOperationType.CREDIT_REVERSAL
                || result.data().status() != OperationStatus.POSTED || result.data().journalId() == null
                || new BigDecimal(result.data().amount()).compareTo(refund.amount()) != 0) {
            refunds.updateOutcome(refund.refundId(), PaymentRefundStatus.REFUND_SUCCEEDED,
                    PaymentAccountStatus.UNKNOWN, providerResult.channelOrderNo(),
                    result == null || result.code() == null ? "ACCOUNT_OUTCOME_UNKNOWN" : result.code(), now());
            return get(refund.refundId());
        }
        Instant completedAt = now();
        refunds.updateOutcome(refund.refundId(), PaymentRefundStatus.REVERSED, PaymentAccountStatus.POSTED,
                providerResult.channelOrderNo(), null, completedAt);
        if (businessMetrics != null) {
            businessMetrics.recordRefundConvergence(payment.channelId(), "reversed",
                    java.time.Duration.between(refund.createdAt(), completedAt));
        }
        return get(refund.refundId());
    }

    public static String accountReversalOperationId(PaymentRefund refund) {
        return "payment-refund-" + refund.refundId();
    }

    private static PaymentRefund requireSameRequest(PaymentRefund existing, PaymentRefundDTO request, boolean closureRefund) {
        if (!existing.refundId().equals(request.refundId()) || !existing.paymentId().equals(request.paymentId())
                || !existing.refundRequestNo().equals(request.refundRequestNo())
                || existing.amount().compareTo(new BigDecimal(request.amount())) != 0
                || existing.currency() != request.currency() || !existing.reason().equals(request.reason())
                || existing.closureRefund() != closureRefund) {
            throw new BizException("IDEMPOTENCY_CONFLICT", "Refund identity conflicts with an existing request");
        }
        return existing;
    }

    public PaymentRefund recoverProviderRefund(PaymentRefund refund) {
        PaymentRefund recovered;
        if (refund.closureRefund() && refund.refundStatus() == PaymentRefundStatus.REFUND_FAILED) {
            PaymentIntent payment = payments.findById(refund.paymentId());
            recovered = payment == null ? refund : releaseClosureFunds(payment, refund);
        } else if (refund.refundStatus() == PaymentRefundStatus.REFUND_SUCCEEDED) {
            PaymentIntent payment = payments.findById(refund.paymentId());
            recovered = payment == null ? refund : reverseAccountCredit(payment, refund,
                    new PaymentProviderAdapter.ProviderPaymentResult(refund.channelRefundNo(), null,
                            PaymentProviderOutcome.SUCCEEDED, null));
        } else {
            recovered = submitProviderRefund(refund, refund.refundStatus() != PaymentRefundStatus.REFUND_REQUESTED);
        }
        refreshAggregateStatus(refund.paymentId());
        return recovered;
    }

    private PaymentRefund releaseClosureFunds(PaymentIntent payment, PaymentRefund refund) {
        if (refund.accountStatus() != PaymentAccountStatus.UNKNOWN) return refund;
        var released = account.releaseClosureRefund(payment.accountId(), accountReversalOperationId(refund));
        if (released == null || !"SUCCESS".equals(released.code())) return refund;
        refunds.updateOutcome(refund.refundId(), PaymentRefundStatus.REFUND_FAILED, PaymentAccountStatus.NOT_SUBMITTED,
                refund.channelRefundNo(), refund.failureCode(), now());
        return get(refund.refundId());
    }

    private static boolean isPosted(PaymentIntent payment) {
        return payment.platformStatus() == com.onecard.payment.api.dto.PaymentPlatformStatus.SUCCEEDED
                && payment.accountStatus() == PaymentAccountStatus.POSTED;
    }

    private void refreshAggregateStatus(UUID paymentId) {
        PaymentIntent payment = payments.findById(paymentId);
        if (payment != null) {
            payments.updateRefundStatus(paymentId, refunds.aggregateStatus(paymentId, payment.amount()), now());
        }
    }

    public PaymentRefund get(UUID refundId) {
        PaymentRefund value = refunds.find(refundId);
        if (value == null) throw new BizException("NOT_FOUND", "Refund was not found");
        return value;
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
