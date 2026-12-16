package com.onecard.notification.service;

import com.onecard.common.exception.BizException;
import com.onecard.notification.api.dto.NotificationDeliveryStatus;
import com.onecard.notification.entity.NotificationDeliveryWork;
import com.onecard.notification.mapper.NotificationDeliveryMapper;
import com.onecard.notification.config.NotificationMetrics;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class NotificationDeliveryProcessor {
    private final NotificationDeliveryMapper mapper;
    private final NotificationPreferenceService preferences;
    private final NotificationTemplateService templates;
    private final NotificationProviderRegistry providers;
    private final NotificationRetryPolicy retryPolicy;
    private final Clock clock;
    private final NotificationMetrics metrics;

    @Autowired
    public NotificationDeliveryProcessor(NotificationDeliveryMapper mapper, NotificationPreferenceService preferences,
            NotificationTemplateService templates, NotificationProviderRegistry providers,
            tools.jackson.databind.json.JsonMapper json, NotificationMetrics metrics) {
        this(mapper, preferences, templates, providers, new NotificationRetryPolicy(5, java.time.Duration.ofMinutes(30)),
                Clock.systemUTC(), metrics);
    }

    NotificationDeliveryProcessor(NotificationDeliveryMapper mapper, NotificationPreferenceService preferences,
            NotificationTemplateService templates, NotificationProviderRegistry providers,
            tools.jackson.databind.json.JsonMapper json) {
        this(mapper, preferences, templates, providers, json, null);
    }

    NotificationDeliveryProcessor(NotificationDeliveryMapper mapper, NotificationPreferenceService preferences,
            NotificationTemplateService templates, NotificationProviderRegistry providers,
            NotificationRetryPolicy retryPolicy, Clock clock) {
        this(mapper, preferences, templates, providers, retryPolicy, clock, null);
    }

    NotificationDeliveryProcessor(NotificationDeliveryMapper mapper, NotificationPreferenceService preferences,
            NotificationTemplateService templates, NotificationProviderRegistry providers,
            NotificationRetryPolicy retryPolicy, Clock clock, NotificationMetrics metrics) {
        this.mapper = mapper;
        this.preferences = preferences;
        this.templates = templates;
        this.providers = providers;
        this.retryPolicy = retryPolicy;
        this.clock = clock;
        this.metrics = metrics;
    }

    public boolean processNext() {
        Instant now = clock.instant();
        NotificationDeliveryWork work = mapper.claimNext(now, now.plusSeconds(60));
        if (work == null) return false;
        if (mapper.currentAggregateVersion(work.tenantId(), work.aggregateType(), work.aggregateId())
                > work.aggregateVersion()) {
            finish(work, NotificationDeliveryStatus.SUPPRESSED, "STALE_AGGREGATE_VERSION", "STALE_AGGREGATE_VERSION", null,
                    now);
            return true;
        }
        if (!preferences.enabled(work.tenantId(), work.recipientRef(), work.eventType(), work.channel())) {
            finish(work, NotificationDeliveryStatus.SUPPRESSED, "UNSUBSCRIBED", "UNSUBSCRIBED", null, now);
            return true;
        }
        try {
            String body = templates.render(work.templateCode(), work.channel(), "zh-CN", work.payload());
            String requestDigest = digest(body);
            NotificationProviderResult result = providers.require(work.channel()).send(new NotificationProviderRequest(
                    work.notificationId(), work.recipientRef(), work.channel(), body, requestDigest));
            handleProviderResult(work, result, requestDigest, now);
        } catch (BizException exception) {
            finishWithAttempt(work, NotificationDeliveryStatus.FAILED, "NOT_ATTEMPTED", exception.getCode(), null,
                    digest(exception.getCode()), now);
            mapper.insertDeadLetter(work, exception.getCode(), "Template or policy validation failed", now);
        } catch (RuntimeException exception) {
            handleProviderResult(work, new NotificationProviderResult(
                    NotificationProviderResult.Outcome.TEMPORARY_FAILURE, "PROCESSING_FAILURE", "PROCESSING_FAILURE", null),
                    null, now);
        }
        return true;
    }

    private void handleProviderResult(NotificationDeliveryWork work, NotificationProviderResult result,
            String requestDigest, Instant now) {
        NotificationDeliveryStatus status;
        Instant nextAttempt = null;
        String providerProfile = providers.profileName(work.channel());
        if (metrics != null) metrics.providerResult(work.channel().name(), providerProfile, result.outcome().name());
        switch (result.outcome()) {
            case SUCCESS -> status = NotificationDeliveryStatus.SENT;
            case TEMPORARY_FAILURE -> {
                status = retryPolicy.exhausted(work.attemptCount()) ? NotificationDeliveryStatus.FAILED
                        : NotificationDeliveryStatus.RETRY_WAITING;
                if (status == NotificationDeliveryStatus.RETRY_WAITING) nextAttempt = retryPolicy.nextAttemptAt(now,
                        work.attemptCount());
            }
            case RATE_LIMITED -> {
                status = retryPolicy.exhausted(work.attemptCount()) ? NotificationDeliveryStatus.FAILED
                        : NotificationDeliveryStatus.RATE_LIMITED;
                if (status == NotificationDeliveryStatus.RATE_LIMITED) nextAttempt = retryPolicy.nextAttemptAt(now,
                        work.attemptCount());
            }
            case PERMANENT_FAILURE -> status = NotificationDeliveryStatus.FAILED;
            case UNKNOWN -> status = NotificationDeliveryStatus.MANUAL_REVIEW;
            default -> throw new IllegalStateException("Unsupported provider outcome");
        }
        finishWithAttempt(work, status, result.providerOutcome(), result.failureCode(), nextAttempt,
                requestDigest, now);
        if (status == NotificationDeliveryStatus.FAILED || status == NotificationDeliveryStatus.MANUAL_REVIEW) {
            mapper.insertDeadLetter(work, result.failureCode() == null ? "DELIVERY_FAILED" : result.failureCode(),
                    "Provider outcome requires review", now);
        }
    }

    private void finish(NotificationDeliveryWork work, NotificationDeliveryStatus status, String outcome,
            String failureCode, String requestDigest, Instant now) {
        finishWithAttempt(work, status, outcome, failureCode, null, requestDigest, now);
    }

    private void finishWithAttempt(NotificationDeliveryWork work, NotificationDeliveryStatus status, String outcome,
            String failureCode, Instant nextAttempt, String requestDigest, Instant now) {
        mapper.recordAttempt(work, providers.profileName(work.channel()), requestDigest, outcome, failureCode,
                null, now, now);
        mapper.finish(work, status, outcome, failureCode, nextAttempt, now);
        if (metrics != null) metrics.deliveryResult(work.channel().name(), providers.profileName(work.channel()), status.name());
    }

    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
