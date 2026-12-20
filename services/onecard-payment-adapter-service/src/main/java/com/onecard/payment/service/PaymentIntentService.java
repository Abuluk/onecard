package com.onecard.payment.service;

import com.onecard.common.exception.BizException;
import com.onecard.payment.api.dto.PaymentIntentDTO;
import com.onecard.payment.api.dto.PaymentEnvironment;
import com.onecard.payment.api.dto.PaymentProvider;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotPageVO;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotQuery;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotVO;
import com.onecard.payment.config.PaymentChannelRegistry;
import com.onecard.payment.config.PaymentBusinessMetrics;
import com.onecard.payment.entity.PaymentIntent;
import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentCreditConfirmationDTO;
import com.onecard.payment.api.dto.PaymentProviderOutcome;
import com.onecard.payment.mapper.PaymentChannelAttemptMapper;
import com.onecard.payment.mapper.PaymentIntentMapper;
import com.onecard.payment.mapper.PaymentRefundMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentIntentService {
    private static final String ALIPAY_BARCODE_PRODUCT = "ALIPAY_BARCODE";
    private static final String ALIPAY_PRECREATE_PRODUCT = "ALIPAY_PRECREATE";
    private final PaymentIntentMapper mapper;
    private final PaymentChannelRegistry channels;
    private final PaymentChannelAttemptMapper attempts;
    private final PaymentCreditService credits;
    private final PaymentRefundMapper refunds;
    private final Clock clock;
    private final PaymentBusinessMetrics businessMetrics;
    private final PaymentNotificationOutboxService notificationOutbox;

    @Autowired
    public PaymentIntentService(PaymentIntentMapper mapper, PaymentChannelRegistry channels,
            PaymentChannelAttemptMapper attempts, PaymentCreditService credits, PaymentRefundMapper refunds,
            PaymentBusinessMetrics businessMetrics, PaymentNotificationOutboxService notificationOutbox) {
        this(mapper, channels, attempts, credits, refunds, Clock.systemUTC(), businessMetrics, notificationOutbox);
    }

    public PaymentIntentService(PaymentIntentMapper mapper, PaymentChannelRegistry channels,
            PaymentChannelAttemptMapper attempts, PaymentCreditService credits, PaymentRefundMapper refunds,
            PaymentBusinessMetrics businessMetrics) {
        this(mapper, channels, attempts, credits, refunds, Clock.systemUTC(), businessMetrics, null);
    }

    PaymentIntentService(PaymentIntentMapper mapper, PaymentChannelRegistry channels,
            PaymentChannelAttemptMapper attempts, PaymentCreditService credits, Clock clock) {
        this(mapper, channels, attempts, credits, null, clock, null, null);
    }

    PaymentIntentService(PaymentIntentMapper mapper, PaymentChannelRegistry channels,
            PaymentChannelAttemptMapper attempts, PaymentCreditService credits, PaymentRefundMapper refunds, Clock clock) {
        this(mapper, channels, attempts, credits, refunds, clock, null, null);
    }

    PaymentIntentService(PaymentIntentMapper mapper, PaymentChannelRegistry channels,
            PaymentChannelAttemptMapper attempts, PaymentCreditService credits, PaymentRefundMapper refunds, Clock clock,
            PaymentBusinessMetrics businessMetrics) {
        this(mapper, channels, attempts, credits, refunds, clock, businessMetrics, null);
    }

    PaymentIntentService(PaymentIntentMapper mapper, PaymentChannelRegistry channels,
            PaymentChannelAttemptMapper attempts, PaymentCreditService credits, PaymentRefundMapper refunds, Clock clock,
            PaymentBusinessMetrics businessMetrics, PaymentNotificationOutboxService notificationOutbox) {
        this.mapper = mapper;
        this.channels = channels;
        this.attempts = attempts;
        this.credits = credits;
        this.refunds = refunds;
        this.clock = clock;
        this.businessMetrics = businessMetrics;
        this.notificationOutbox = notificationOutbox;
    }

    @Transactional
    public PaymentIntent create(PaymentIntentDTO request) {
        var profile = channels.requireEnabled(request.channelId());
        channels.requireAdapter(profile);
        validateProviderRequest(profile, request);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (!request.expiresAt().isAfter(now)) throw new BizException("PAYMENT_EXPIRED", "Payment expiry must be in the future");
        String digest = digest(request);
        UUID paymentId = UUID.randomUUID();
        PaymentIntent payment;
        try {
            mapper.insert(paymentId, request, digest, now);
            payment = mapper.findById(paymentId);
        } catch (DuplicateKeyException conflict) {
            payment = mapper.findByOperationId(request.operationId());
            if (payment == null || !payment.requestDigest().equals(digest)) {
                throw new BizException("IDEMPOTENCY_CONFLICT", "Payment intent identity conflicts with an existing request");
            }
        }
        return submitIfCreated(payment, request.paymentAuthCode());
    }

    public PaymentIntent submitIfCreated(PaymentIntent payment) {
        return submitIfCreated(payment, null);
    }

    private PaymentIntent submitIfCreated(PaymentIntent payment, String paymentAuthCode) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (!mapper.claimSubmission(payment.paymentId(), now)) return mapper.findById(payment.paymentId());
        PaymentIntent submitting = mapper.findById(payment.paymentId());
        var profile = channels.requireEnabled(submitting.channelId());
        PaymentProviderAdapter adapter = channels.requireAdapter(profile);
        UUID attemptId = attempts.begin(submitting.paymentId(), "PAYMENT_CREATE", submitting.merchantOrderNo(), now);
        PaymentProviderAdapter.ProviderPaymentResult result;
        try {
            result = java.util.Objects.requireNonNull(adapter.create(profile, submitting, paymentAuthCode),
                    "Provider adapter must return a normalized result");
        } catch (RuntimeException uncertain) {
            Instant completedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
            mapper.updateChannelOutcome(submitting.paymentId(), null,
                    com.onecard.payment.api.dto.PaymentPlatformStatus.UNKNOWN,
                    com.onecard.payment.api.dto.PaymentChannelStatus.UNKNOWN, "CHANNEL_OUTCOME_UNKNOWN", completedAt);
            attempts.complete(attemptId, "UNKNOWN", null, null, "PROVIDER_RESULT_UNKNOWN", completedAt);
            return mapper.findById(submitting.paymentId());
        }
        Instant completedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        mapper.updateChannelOutcome(submitting.paymentId(), result.channelOrderNo(), result.platformStatus(),
                result.channelStatus(), result.providerCode(), completedAt);
        recordNotification(submitting.paymentId());
        if (result.paymentPayload() != null) {
            mapper.updatePaymentPayload(submitting.paymentId(), result.paymentPayload(), completedAt);
        }
        attempts.complete(attemptId, result.outcome().name(), result.providerCode(), result.responseDigest(), null,
                completedAt);
        if (result.outcome() == PaymentProviderOutcome.SUCCEEDED) postAccountCredit(submitting);
        return mapper.findById(submitting.paymentId());
    }

    @Transactional
    public PaymentIntent queryProviderState(UUID paymentId) {
        PaymentIntent payment = get(paymentId);
        if (payment.platformStatus() != com.onecard.payment.api.dto.PaymentPlatformStatus.UNKNOWN
                && payment.platformStatus() != com.onecard.payment.api.dto.PaymentPlatformStatus.PENDING
                && payment.platformStatus() != com.onecard.payment.api.dto.PaymentPlatformStatus.SUBMITTING
                && !(payment.platformStatus() == com.onecard.payment.api.dto.PaymentPlatformStatus.FAILED
                        && uncertainProviderFailure(payment.failureCode()))) return payment;
        var profile = channels.requireEnabled(payment.channelId());
        PaymentProviderAdapter adapter = channels.requireAdapter(profile);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        UUID attemptId = attempts.begin(payment.paymentId(), "PAYMENT_QUERY", payment.merchantOrderNo(), now);
        try {
            PaymentProviderAdapter.ProviderPaymentResult result = adapter.query(profile, payment);
            Instant completedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
            mapper.updateChannelOutcome(payment.paymentId(), result.channelOrderNo(), result.platformStatus(),
                    result.channelStatus(), result.providerCode(), completedAt);
            recordNotification(payment.paymentId());
            attempts.complete(attemptId, result.outcome().name(), result.providerCode(), result.responseDigest(), null,
                    completedAt);
            if (result.outcome() == PaymentProviderOutcome.SUCCEEDED
                    && payment.accountStatus() != PaymentAccountStatus.POSTED) postAccountCredit(payment);
        } catch (RuntimeException uncertain) {
            attempts.complete(attemptId, "UNKNOWN", null, null, "PROVIDER_QUERY_UNKNOWN",
                    clock.instant().truncatedTo(ChronoUnit.MICROS));
        }
        return mapper.findById(paymentId);
    }

    @Transactional
    public PaymentIntent refreshPrecreatePayload(UUID paymentId) {
        PaymentIntent payment = get(paymentId);
        if (payment.paymentPayload() != null && !payment.paymentPayload().isBlank()) return payment;
        if (payment.platformStatus() == com.onecard.payment.api.dto.PaymentPlatformStatus.UNKNOWN
                || payment.platformStatus() == com.onecard.payment.api.dto.PaymentPlatformStatus.PENDING) {
            payment = queryProviderState(paymentId);
            if (payment.paymentPayload() != null && !payment.paymentPayload().isBlank()) return payment;
        }
        if (payment.platformStatus() != com.onecard.payment.api.dto.PaymentPlatformStatus.UNKNOWN
                && payment.platformStatus() != com.onecard.payment.api.dto.PaymentPlatformStatus.PENDING) {
            return payment;
        }
        var profile = channels.requireEnabled(payment.channelId());
        if (!ALIPAY_PRECREATE_PRODUCT.equals(profile.product())) {
            throw new BizException("PAYMENT_QR_UNAVAILABLE", "The selected payment channel does not provide a QR code");
        }
        PaymentProviderAdapter adapter = channels.requireAdapter(profile);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        UUID attemptId = attempts.begin(payment.paymentId(), "PAYMENT_CREATE_RETRY", payment.merchantOrderNo(), now);
        PaymentProviderAdapter.ProviderPaymentResult result;
        try {
            result = java.util.Objects.requireNonNull(adapter.create(profile, payment, null),
                    "Provider adapter must return a normalized result");
        } catch (RuntimeException uncertain) {
            Instant completedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
            attempts.complete(attemptId, "UNKNOWN", null, null, "PROVIDER_QR_RECOVERY_UNKNOWN", completedAt);
            return mapper.findById(paymentId);
        }
        Instant completedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        attempts.complete(attemptId, result.outcome().name(), result.providerCode(), result.responseDigest(), null,
                completedAt);
        if (result.outcome() == PaymentProviderOutcome.PENDING && result.paymentPayload() != null
                && !result.paymentPayload().isBlank()) {
            mapper.updateChannelOutcome(paymentId, result.channelOrderNo(), result.platformStatus(),
                    result.channelStatus(), result.providerCode(), completedAt);
            mapper.updatePaymentPayload(paymentId, result.paymentPayload(), completedAt);
        } else if (result.outcome() == PaymentProviderOutcome.SUCCEEDED) {
            mapper.updateChannelOutcome(paymentId, result.channelOrderNo(), result.platformStatus(),
                    result.channelStatus(), result.providerCode(), completedAt);
            postAccountCredit(payment);
        }
        return mapper.findById(paymentId);
    }

    @Transactional
    public PaymentIntent close(UUID paymentId) {
        PaymentIntent payment = get(paymentId);
        if (payment.platformStatus() != com.onecard.payment.api.dto.PaymentPlatformStatus.PENDING
                && payment.platformStatus() != com.onecard.payment.api.dto.PaymentPlatformStatus.UNKNOWN) {
            throw new BizException("PAYMENT_NOT_CLOSABLE", "Only pending or unknown payments can be closed");
        }
        var profile = channels.requireEnabled(payment.channelId());
        PaymentProviderAdapter adapter = channels.requireAdapter(profile);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        UUID attemptId = attempts.begin(payment.paymentId(), "PAYMENT_CLOSE", payment.merchantOrderNo(), now);
        PaymentProviderAdapter.ProviderPaymentResult result;
        try {
            result = java.util.Objects.requireNonNull(adapter.close(profile, payment),
                    "Provider adapter must return a normalized close result");
        } catch (RuntimeException uncertain) {
            Instant completedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
            mapper.updateChannelOutcome(payment.paymentId(), null,
                    com.onecard.payment.api.dto.PaymentPlatformStatus.UNKNOWN,
                    com.onecard.payment.api.dto.PaymentChannelStatus.UNKNOWN, "CHANNEL_CLOSE_OUTCOME_UNKNOWN", completedAt);
            recordNotification(payment.paymentId());
            attempts.complete(attemptId, "UNKNOWN", null, null, "PROVIDER_CLOSE_OUTCOME_UNKNOWN", completedAt);
            return mapper.findById(paymentId);
        }
        Instant completedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        attempts.complete(attemptId, result.outcome().name(), result.providerCode(), result.responseDigest(), null,
                completedAt);
        if (result.outcome() == PaymentProviderOutcome.CLOSED || result.outcome() == PaymentProviderOutcome.UNKNOWN) {
            mapper.updateChannelOutcome(payment.paymentId(), result.channelOrderNo(), result.platformStatus(),
                    result.channelStatus(), result.providerCode(), completedAt);
            recordNotification(payment.paymentId());
        }
        if (result.outcome() == PaymentProviderOutcome.FAILED) {
            throw new BizException("PAYMENT_CLOSE_REJECTED", "The provider did not close the payment");
        }
        return mapper.findById(paymentId);
    }

    private void postAccountCredit(PaymentIntent payment) {
        PaymentAccountStatus metricStatus = PaymentAccountStatus.UNKNOWN;
        Instant completedAt;
        try {
            com.onecard.payment.entity.PaymentCredit credit = credits.submit(new PaymentCreditConfirmationDTO(
                    payment.operationId(), payment.accountId(), payment.amount().toPlainString(), payment.currency(),
                    "PAYMENT_CHANNEL", "PAYMENT_INTENT:" + payment.paymentId()));
            PaymentAccountStatus status = credit.accountJournalId() == null
                    ? PaymentAccountStatus.UNKNOWN : PaymentAccountStatus.POSTED;
            completedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
            mapper.updateAccountOutcome(payment.paymentId(), status, credit.accountJournalId(),
                    status == PaymentAccountStatus.UNKNOWN ? "ACCOUNT_OUTCOME_UNKNOWN" : null, completedAt);
            recordNotification(payment.paymentId());
            metricStatus = status;
        } catch (RuntimeException unresolved) {
            completedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
            mapper.updateAccountOutcome(payment.paymentId(), PaymentAccountStatus.UNKNOWN, null,
                    "ACCOUNT_OUTCOME_UNKNOWN", completedAt);
            recordNotification(payment.paymentId());
        }
        if (businessMetrics != null) {
            businessMetrics.recordAccountPostingDelay(payment.channelId(),
                    metricStatus == PaymentAccountStatus.POSTED ? "posted" : "unknown",
                    java.time.Duration.between(payment.createdAt(), completedAt));
        }
    }

    private void recordNotification(UUID paymentId) {
        if (notificationOutbox == null) return;
        notificationOutbox.record(mapper.findById(paymentId));
    }

    public PaymentIntent get(UUID paymentId) {
        PaymentIntent value = mapper.findById(paymentId);
        if (value == null) throw new BizException("NOT_FOUND", "Payment intent was not found");
        return value;
    }

    public List<PaymentIntent> listByAccountId(UUID accountId, int page, int size) {
        return mapper.findByAccountId(accountId, page, size);
    }

    public long countByAccountId(UUID accountId) {
        return mapper.countByAccountId(accountId);
    }

    public PaymentIntent getByOperationId(String operationId) {
        PaymentIntent value = mapper.findByOperationId(operationId);
        if (value == null) throw new BizException("NOT_FOUND", "Payment intent was not found");
        return value;
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public PaymentReconciliationSnapshotPageVO reconciliationSnapshots(PaymentReconciliationSnapshotQuery query) {
        if (query.channelId() == null || query.channelId().isBlank() || query.from() == null || query.to() == null
                || !query.from().isBefore(query.to())
                || Duration.between(query.from(), query.to()).compareTo(Duration.ofDays(2)) > 0) {
            throw new BizException("RECONCILIATION_RANGE_INVALID", "Reconciliation range must be positive and at most two days");
        }
        if (query.afterPaymentId() != null && query.snapshotAt() == null) {
            throw new BizException("RECONCILIATION_CURSOR_INVALID", "Payment snapshot cursor must include snapshotAt");
        }
        if (query.snapshotAt() != null && (query.snapshotAt().isBefore(query.from())
                || query.snapshotAt().isAfter(Instant.now().plusSeconds(5)))) {
            throw new BizException("RECONCILIATION_SNAPSHOT_INVALID", "Payment snapshot time is invalid");
        }
        if (query.limit() < 1 || query.limit() > 500) {
            throw new BizException("RECONCILIATION_LIMIT_INVALID", "Payment snapshot page size must be between 1 and 500");
        }

        var read = mapper.findForReconciliation(query, query.limit() + 1);
        List<PaymentIntent> payments = read.payments();
        boolean hasMore = payments.size() > query.limit();
        List<PaymentIntent> items = hasMore ? payments.subList(0, query.limit()) : payments;
        return snapshotPage(query, read.snapshotAt(), items, hasMore);
    }

    private PaymentReconciliationSnapshotPageVO snapshotPage(PaymentReconciliationSnapshotQuery query,
            Instant snapshotAt, List<PaymentIntent> payments, boolean hasMore) {
        java.util.List<UUID> paymentIds = payments.stream().map(PaymentIntent::paymentId).toList();
        Map<UUID, Instant> completedAtByPayment = attempts.firstSuccessfulResponses(paymentIds, snapshotAt);
        Map<UUID, List<com.onecard.payment.entity.PaymentRefund>> refundsByPayment =
                refunds.findForReconciliation(paymentIds, query.from(), query.to(), snapshotAt).stream()
                        .collect(java.util.stream.Collectors.groupingBy(com.onecard.payment.entity.PaymentRefund::paymentId));
        List<PaymentReconciliationSnapshotVO> snapshots = payments.stream().map(payment -> new PaymentReconciliationSnapshotVO(
                payment.paymentId(), payment.operationId(), payment.accountId(), payment.merchantOrderNo(),
                payment.channelOrderNo(), payment.amount().toPlainString(), payment.currency(),
                completedAtByPayment.get(payment.paymentId()),
                payment.platformStatus(), payment.accountStatus(),
                payment.accountJournalId(), refundsByPayment.getOrDefault(payment.paymentId(), List.of())
                        .stream().map(refund -> new com.onecard.payment.api.dto.PaymentReconciliationRefundVO(
                                refund.refundId(), refund.refundRequestNo(),
                                PaymentRefundService.accountReversalOperationId(refund),
                                refund.amount().toPlainString(), refund.refundStatus(),
                                refund.accountStatus(), refund.updatedAt())).toList())).toList();
        Instant completeThrough = query.to().isBefore(snapshotAt) ? query.to() : snapshotAt;
        boolean complete = !completeThrough.isBefore(query.to());
        UUID nextPaymentId = hasMore ? snapshots.getLast().paymentId() : null;
        return new PaymentReconciliationSnapshotPageVO(snapshots, nextPaymentId, hasMore,
                snapshotAt, completeThrough, complete);
    }

    private static String digest(PaymentIntentDTO request) {
        String value = request.operationId() + "|" + request.accountId() + "|" + request.amount() + "|"
                + request.currency() + "|" + request.channelId() + "|" + request.merchantOrderNo() + "|" + request.expiresAt();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static void validateProviderRequest(com.onecard.payment.config.PaymentChannelProfile profile,
            PaymentIntentDTO request) {
        if (profile.provider() != PaymentProvider.ALIPAY) return;
        if (ALIPAY_BARCODE_PRODUCT.equals(profile.product())
                && (request.paymentAuthCode() == null || request.paymentAuthCode().isBlank())) {
            throw new BizException("PAYMENT_AUTH_CODE_REQUIRED", "Alipay barcode payment requires a buyer auth code");
        }
        if (ALIPAY_PRECREATE_PRODUCT.equals(profile.product())
                && request.paymentAuthCode() != null && !request.paymentAuthCode().isBlank()) {
            throw new BizException("PAYMENT_AUTH_CODE_INVALID", "Alipay precreate does not accept a buyer auth code");
        }
    }

    private static boolean uncertainProviderFailure(String failureCode) {
        return failureCode != null && (failureCode.endsWith("ACQ.SYSTEM_ERROR")
                || failureCode.endsWith("ACQ.TRADE_STATUS_ERROR")
                || failureCode.endsWith("ACQ.TRADE_NOT_EXIST"));
    }
}
