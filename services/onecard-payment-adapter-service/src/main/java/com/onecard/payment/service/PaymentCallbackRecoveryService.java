package com.onecard.payment.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.AccountOperationType;
import com.onecard.account.api.dto.OperationStatus;
import com.onecard.account.api.dto.ReverseCreditFundsDTO;
import com.onecard.common.result.Result;
import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentCallbackEventType;
import com.onecard.payment.api.dto.PaymentChannelStatus;
import com.onecard.payment.api.dto.PaymentCreditConfirmationDTO;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.api.dto.PaymentPlatformStatus;
import com.onecard.payment.api.dto.PaymentRefundStatus;
import com.onecard.payment.entity.PaymentCallbackEvent;
import com.onecard.payment.entity.PaymentIntent;
import com.onecard.payment.entity.PaymentRefund;
import com.onecard.payment.mapper.PaymentCallbackMapper;
import com.onecard.payment.mapper.PaymentIntentMapper;
import com.onecard.payment.mapper.PaymentRefundMapper;
import com.onecard.payment.config.PaymentCallbackMetrics;
import com.onecard.payment.config.PaymentBusinessMetrics;
import com.onecard.payment.service.PaymentCreditService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;

@ConditionalOnProperty(name = "onecard.payment.recovery.enabled", havingValue = "true")
public class PaymentCallbackRecoveryService {
    private static final Logger LOG = LoggerFactory.getLogger(PaymentCallbackRecoveryService.class);
    private final PaymentCallbackMapper callbacks;
    private final PaymentIntentMapper payments;
    private final PaymentRefundMapper refunds;
    private final PaymentCreditService credits;
    private final PaymentIntentService paymentIntents;
    private final PaymentNotificationOutboxService notificationOutbox;
    private final AccountServiceClient account;
    private final Clock clock;
    private final PaymentCallbackMetrics metrics;
    private final PaymentBusinessMetrics businessMetrics;

    public PaymentCallbackRecoveryService(PaymentCallbackMapper callbacks, PaymentIntentMapper payments,
            PaymentRefundMapper refunds, PaymentCreditService credits, PaymentIntentService paymentIntents,
            PaymentNotificationOutboxService notificationOutbox, AccountServiceClient account, Clock clock,
            PaymentCallbackMetrics metrics,
            PaymentBusinessMetrics businessMetrics) {
        this.callbacks = callbacks;
        this.payments = payments;
        this.refunds = refunds;
        this.credits = credits;
        this.paymentIntents = paymentIntents;
        this.notificationOutbox = notificationOutbox;
        this.account = account;
        this.clock = clock;
        this.metrics = metrics;
        this.businessMetrics = businessMetrics;
    }

    @Scheduled(fixedDelayString = "${onecard.payment.recovery.poll-delay-ms:100}")
    public void recoverNext() {
        if (paymentIntents != null) {
            for (java.util.UUID paymentId : payments.nextProviderRecoveryBatch(now().minusSeconds(30), 128)) {
                try {
                    paymentIntents.queryProviderState(paymentId);
                } catch (RuntimeException failure) {
                    LOG.warn("payment_provider_query_recovery_failed paymentId={} exceptionType={}", paymentId,
                            failure.getClass().getName());
                }
            }
        }
        for (java.util.UUID paymentId : payments.nextAccountRecoveryBatch(128)) {
            try {
                PaymentIntent payment = payments.findById(paymentId);
                if (payment == null) continue;
                com.onecard.payment.entity.PaymentCredit credit = credits.get(payment.operationId());
                if (credit.state() == com.onecard.payment.entity.PaymentCredit.State.ACCOUNT_POSTED
                        || credit.state() == com.onecard.payment.entity.PaymentCredit.State.COMPLETED) {
                    payments.updateAccountOutcome(payment.paymentId(), com.onecard.payment.api.dto.PaymentAccountStatus.POSTED,
                            credit.accountJournalId(), null, now());
                    recordNotification(payment.paymentId());
                }
            } catch (RuntimeException failure) {
                LOG.warn("payment_account_outcome_recovery_failed paymentId={} exceptionType={}", paymentId,
                        failure.getClass().getName());
            }
        }
        for (PaymentCallbackEvent callback : callbacks.nextPending(128)) {
            var processing = metrics.startProcessing();
            String result = "completed";
            try {
                if (callback.eventType() == PaymentCallbackEventType.PAYMENT) processPayment(callback);
                else processRefund(callback);
            } catch (RuntimeException failure) {
                result = "error";
                LOG.warn("payment_callback_recovery_failed callbackId={} exceptionType={}", callback.callbackId(),
                        failure.getClass().getName());
            } finally {
                metrics.finishProcessing(processing, callback, result,
                        java.time.Duration.between(callback.receivedAt(), now()));
            }
        }
    }

    private void processPayment(PaymentCallbackEvent callback) {
        PaymentIntent payment = callback.paymentId() == null
                ? payments.findByChannelOrderNo(callback.channelId(), callback.channelOrderNo())
                : payments.findById(callback.paymentId());
        if (payment == null) return;
        Instant now = now();
        if ("FAILED".equals(callback.outcome())) {
            payments.updateChannelOutcome(payment.paymentId(), callback.channelOrderNo(), PaymentPlatformStatus.FAILED,
                    PaymentChannelStatus.FAILED, "CHANNEL_PAYMENT_FAILED", now);
            recordNotification(payment.paymentId());
            callbacks.markProcessed(callback.callbackId(), "PROCESSED", now);
            return;
        }
        if ("PENDING".equals(callback.outcome())) {
            payments.updateChannelOutcome(payment.paymentId(), callback.channelOrderNo(), PaymentPlatformStatus.PENDING,
                    PaymentChannelStatus.ACCEPTED, null, now);
            recordNotification(payment.paymentId());
            callbacks.markProcessed(callback.callbackId(), "PROCESSED", now);
            return;
        }
        payments.updateChannelOutcome(payment.paymentId(), callback.channelOrderNo(), PaymentPlatformStatus.SUCCEEDED,
                PaymentChannelStatus.SUCCEEDED, null, now);
        recordNotification(payment.paymentId());
        String sourceRef = "PAYMENT_INTENT:" + payment.paymentId();
        var result = credits.submit(new PaymentCreditConfirmationDTO(payment.operationId(), payment.accountId(),
                payment.amount().toPlainString(), payment.currency(), "PAYMENT_CHANNEL", sourceRef));
        PaymentAccountStatus status = result.accountJournalId() != null
                ? PaymentAccountStatus.POSTED : PaymentAccountStatus.UNKNOWN;
        Instant completedAt = now();
        payments.updateAccountOutcome(payment.paymentId(), status, result.accountJournalId(),
                status == PaymentAccountStatus.UNKNOWN ? "ACCOUNT_OUTCOME_UNKNOWN" : null, completedAt);
        recordNotification(payment.paymentId());
        if (businessMetrics != null) {
            businessMetrics.recordAccountPostingDelay(callback.channelId(),
                    status == PaymentAccountStatus.POSTED ? "posted" : "unknown",
                    java.time.Duration.between(payment.createdAt(), completedAt));
        }
        callbacks.markProcessed(callback.callbackId(), "PROCESSED", now());
    }

    private void recordNotification(java.util.UUID paymentId) {
        if (notificationOutbox == null) return;
        notificationOutbox.record(payments.findById(paymentId));
    }

    private void processRefund(PaymentCallbackEvent callback) {
        if (callback.refundId() == null) return;
        PaymentRefund refund = refunds.find(callback.refundId());
        PaymentIntent payment = refund == null ? null : payments.findById(refund.paymentId());
        if (refund == null || payment == null) return;
        if ("FAILED".equals(callback.outcome())) {
            refunds.updateOutcome(refund.refundId(), PaymentRefundStatus.REFUND_FAILED,
                    PaymentAccountStatus.NOT_SUBMITTED, null, "CHANNEL_REFUND_FAILED", now());
            refreshAggregateRefundStatus(payment);
            callbacks.markProcessed(callback.callbackId(), "PROCESSED", now());
            return;
        }
        if ("PENDING".equals(callback.outcome())) {
            refunds.updateOutcome(refund.refundId(), PaymentRefundStatus.REFUND_PENDING,
                    PaymentAccountStatus.NOT_SUBMITTED, null, null, now());
            refreshAggregateRefundStatus(payment);
            callbacks.markProcessed(callback.callbackId(), "PROCESSED", now());
            return;
        }
        Result<com.onecard.account.api.dto.AccountOperationVO> result = account.reverseCredit(
                new ReverseCreditFundsDTO("payment-refund-" + refund.refundId(), payment.accountId(),
                        payment.operationId(), refund.amount().toPlainString(),
                        com.onecard.account.api.dto.CurrencyCode.valueOf(refund.currency().name()),
                        "PAYMENT_REFUND", refund.refundRequestNo(), refund.reason()));
        if (!postedCreditReversal(result, payment, refund)) {
            refunds.updateOutcome(refund.refundId(), PaymentRefundStatus.REFUND_UNKNOWN,
                    PaymentAccountStatus.UNKNOWN, null,
                    result == null || result.code() == null ? "ACCOUNT_UNAVAILABLE" : result.code(), now());
            refreshAggregateRefundStatus(payment);
            callbacks.markProcessed(callback.callbackId(), "ACCOUNT_UNKNOWN", now());
            return;
        }
        refunds.updateOutcome(refund.refundId(), PaymentRefundStatus.REVERSED, PaymentAccountStatus.POSTED,
                callback.channelOrderNo(), null, now());
        refreshAggregateRefundStatus(payment);
        callbacks.markProcessed(callback.callbackId(), "PROCESSED", now());
    }

    private void refreshAggregateRefundStatus(PaymentIntent payment) {
        payments.updateRefundStatus(payment.paymentId(), refunds.aggregateStatus(payment.paymentId(), payment.amount()),
                now());
    }

    private static boolean postedCreditReversal(Result<com.onecard.account.api.dto.AccountOperationVO> result,
            PaymentIntent payment, PaymentRefund refund) {
        if (result == null || !"SUCCESS".equals(result.code()) || result.data() == null) return false;
        var operation = result.data();
        return operation.operationId().equals("payment-refund-" + refund.refundId())
                && operation.accountId().equals(payment.accountId())
                && operation.operationType() == AccountOperationType.CREDIT_REVERSAL
                && operation.status() == OperationStatus.POSTED && operation.journalId() != null
                && new BigDecimal(operation.amount()).compareTo(refund.amount()) == 0;
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
