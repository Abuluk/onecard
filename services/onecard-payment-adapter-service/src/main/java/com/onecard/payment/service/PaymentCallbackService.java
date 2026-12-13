package com.onecard.payment.service;

import com.onecard.common.exception.BizException;
import com.onecard.payment.api.dto.ChannelCallbackDTO;
import com.onecard.payment.api.dto.PaymentCallbackEventType;
import com.onecard.payment.config.PaymentChannelProfile;
import com.onecard.payment.config.PaymentChannelProperties;
import com.onecard.payment.config.PaymentChannelRegistry;
import com.onecard.payment.config.PaymentCallbackMetrics;
import com.onecard.payment.entity.PaymentCallbackEvent;
import com.onecard.payment.entity.PaymentIntent;
import com.onecard.payment.entity.PaymentRefund;
import com.onecard.payment.mapper.PaymentCallbackMapper;
import com.onecard.payment.mapper.PaymentIntentMapper;
import com.onecard.payment.mapper.PaymentRefundMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.net.URLDecoder;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class PaymentCallbackService {
    private final PaymentChannelProperties properties;
    private final PaymentChannelRegistry channels;
    private final java.util.List<PaymentCallbackVerifier> verifiers;
    private final PaymentCallbackMapper callbacks;
    private final PaymentIntentMapper payments;
    private final PaymentRefundMapper refunds;
    private final Clock clock;
    private final PaymentCallbackMetrics metrics;

    @Autowired
    public PaymentCallbackService(PaymentChannelProperties properties, PaymentChannelRegistry channels,
            java.util.List<PaymentCallbackVerifier> verifiers, PaymentCallbackMapper callbacks, PaymentIntentMapper payments,
            PaymentRefundMapper refunds, PaymentCallbackMetrics metrics) {
        this(properties, channels, verifiers, callbacks, payments, refunds, Clock.systemUTC(), metrics);
    }

    PaymentCallbackService(PaymentChannelProperties properties, PaymentChannelRegistry channels,
            java.util.List<PaymentCallbackVerifier> verifiers, PaymentCallbackMapper callbacks, PaymentIntentMapper payments,
            PaymentRefundMapper refunds, Clock clock, PaymentCallbackMetrics metrics) {
        this.properties = properties;
        this.channels = channels;
        this.verifiers = java.util.List.copyOf(verifiers);
        this.callbacks = callbacks;
        this.payments = payments;
        this.refunds = refunds;
        this.clock = clock;
        this.metrics = metrics;
    }

    public PaymentCallbackEvent accept(String channelId, String requestPath, String timestamp, String nonce,
            String signature, String rawBody) {
        if (!properties.getCallback().isEnabled()) {
            throw new BizException("CALLBACK_DISABLED", "Payment callbacks are disabled");
        }
        byte[] body = rawBody.getBytes(StandardCharsets.UTF_8);
        if (body.length > properties.getCallback().getMaxBodyBytes()) {
            throw new BizException("CALLBACK_TOO_LARGE", "Callback request exceeds the configured size limit");
        }
        PaymentChannelProfile profile = channels.requireEnabled(channelId);
        if (!profile.callbackPath().equals(requestPath)) {
            throw new BizException("CALLBACK_ROUTE_INVALID", "Callback route does not match the channel profile");
        }
        PaymentCallbackVerifier verifier = verifiers.stream().filter(value -> value.supports(profile)).findFirst()
                .orElseThrow(() -> new BizException("CALLBACK_SIGNATURE_UNSUPPORTED", "Provider callback verifier is not configured"));
        ChannelCallbackDTO request = verifier.verifyAndNormalize(profile, timestamp, nonce, signature, rawBody);
        return persistAfterVerification(channelId, nonce, rawBody, request);
    }

    public PaymentCallbackEvent acceptAlipay(String channelId, String requestPath, String rawBody) {
        if (!properties.getCallback().isEnabled()) {
            throw new BizException("CALLBACK_DISABLED", "Payment callbacks are disabled");
        }
        byte[] body = rawBody.getBytes(StandardCharsets.UTF_8);
        if (body.length > properties.getCallback().getMaxBodyBytes()) {
            throw new BizException("CALLBACK_TOO_LARGE", "Callback request exceeds the configured size limit");
        }
        PaymentChannelProfile profile = channels.requireEnabled(channelId);
        if (!profile.callbackPath().equals(requestPath)) {
            throw new BizException("CALLBACK_ROUTE_INVALID", "Callback route does not match the channel profile");
        }
        Map<String, String> parameters = parseForm(rawBody);
        String nonce = parameters.get("notify_id");
        if (nonce == null || nonce.isBlank()) {
            throw new BizException("CALLBACK_PAYLOAD_INVALID", "Alipay notification identifier is required");
        }
        PaymentCallbackVerifier verifier = verifiers.stream().filter(value -> value.supports(profile)).findFirst()
                .orElseThrow(() -> new BizException("CALLBACK_SIGNATURE_UNSUPPORTED", "Provider callback verifier is not configured"));
        ChannelCallbackDTO request = verifier.verifyAndNormalize(profile, parameters, rawBody);
        return persistAfterVerification(channelId, nonce, rawBody, request);
    }

    private PaymentCallbackEvent persistAfterVerification(String channelId, String nonce, String rawBody,
            ChannelCallbackDTO request) {
        try {
            return persistVerified(channelId, nonce, rawBody, request);
        } catch (BizException rejection) {
            metrics.recordEvent(channelId, request.eventType(), "rejected");
            throw rejection;
        }
    }

    private PaymentCallbackEvent persistVerified(String channelId, String nonce, String rawBody,
            ChannelCallbackDTO request) {
        if (!channelId.equals(request.channelId())) {
            throw new BizException("CALLBACK_CHANNEL_MISMATCH", "Callback channel does not match its route");
        }
        String digest = sha256(rawBody.getBytes(StandardCharsets.UTF_8));
        PaymentIntent reference = validateReference(request);
        PaymentCallbackEvent existing = callbacks.find(channelId, request.eventId());
        if (existing != null) {
            if (!existing.payloadDigest().equalsIgnoreCase(digest) || !existing.callbackNonce().equals(nonce)) {
                throw new BizException("CALLBACK_EVENT_CONFLICT", "Callback event identity was reused with different content");
            }
            metrics.recordEvent(channelId, request.eventType(), "duplicate");
            return existing;
        }
        PaymentCallbackEvent replay = callbacks.findByNonce(channelId, nonce);
        if (replay != null) throw new BizException("CALLBACK_REPLAY", "Callback nonce has already been used");
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        PaymentCallbackEvent value = new PaymentCallbackEvent(UUID.randomUUID(), channelId, request.eventId(),
                request.eventType(), request.channelOrderNo(), reference.paymentId(), request.refundId(),
                new BigDecimal(request.amount()), request.currency(), request.outcome(), digest, nonce,
                "VERIFIED", "RECEIVED", now, now);
        try {
            callbacks.insert(value);
            metrics.recordEvent(channelId, request.eventType(), "accepted");
            return value;
        } catch (DuplicateKeyException race) {
            PaymentCallbackEvent raced = callbacks.find(channelId, request.eventId());
            if (raced != null && raced.payloadDigest().equalsIgnoreCase(digest) && raced.callbackNonce().equals(nonce)) {
                metrics.recordEvent(channelId, request.eventType(), "duplicate");
                return raced;
            }
            throw new BizException("CALLBACK_REPLAY", "Callback event or nonce was concurrently consumed");
        }
    }

    private static Map<String, String> parseForm(String rawBody) {
        Map<String, String> result = new LinkedHashMap<>();
        try {
            for (String pair : rawBody.split("&")) {
                if (pair.isEmpty()) continue;
                int separator = pair.indexOf('=');
                String key = URLDecoder.decode(separator < 0 ? pair : pair.substring(0, separator), StandardCharsets.UTF_8);
                String value = URLDecoder.decode(separator < 0 ? "" : pair.substring(separator + 1), StandardCharsets.UTF_8);
                if (result.putIfAbsent(key, value) != null) {
                    throw new BizException("CALLBACK_PAYLOAD_INVALID", "Alipay notification has duplicate form fields");
                }
            }
        } catch (IllegalArgumentException malformedForm) {
            throw new BizException("CALLBACK_PAYLOAD_INVALID", "Alipay notification form is malformed");
        }
        return result;
    }

    private PaymentIntent validateReference(ChannelCallbackDTO request) {
        if (request.eventType() == PaymentCallbackEventType.PAYMENT) {
            String lookupOrderNo = request.merchantOrderNo() == null
                    ? request.channelOrderNo() : request.merchantOrderNo();
            PaymentIntent payment = request.paymentId() == null
                    ? payments.findByChannelOrderNo(request.channelId(), lookupOrderNo)
                    : payments.findById(request.paymentId());
            boolean orderMatches = payment != null && (request.merchantOrderNo() == null
                    ? payment.merchantOrderNo().equals(request.channelOrderNo())
                            || request.channelOrderNo().equals(payment.channelOrderNo())
                    : payment.merchantOrderNo().equals(request.merchantOrderNo()));
            boolean providerOrderMatches = payment != null && (payment.channelOrderNo() == null
                    || request.channelOrderNo().equals(payment.channelOrderNo()));
            if (payment == null || !payment.channelId().equals(request.channelId()) || !orderMatches
                    || !providerOrderMatches
                    || payment.amount().compareTo(new BigDecimal(request.amount())) != 0
                    || payment.currency() != request.currency()) {
                throw new BizException("CALLBACK_PAYMENT_MISMATCH", "Callback does not match a payment intent");
            }
            if (request.paymentId() != null && !payment.paymentId().equals(request.paymentId())) {
                throw new BizException("CALLBACK_PAYMENT_MISMATCH", "Callback payment identifier is invalid");
            }
            return payment;
        }
        PaymentRefund refund = request.refundId() == null ? null : refunds.find(request.refundId());
        PaymentIntent payment = refund == null ? null : payments.findById(refund.paymentId());
        if (refund == null || payment == null || !payment.channelId().equals(request.channelId())
                || refund.amount().compareTo(new BigDecimal(request.amount())) != 0
                || refund.currency() != request.currency()
                || !payment.merchantOrderNo().equals(request.channelOrderNo())
                        && !request.channelOrderNo().equals(payment.channelOrderNo())) {
            throw new BizException("CALLBACK_REFUND_MISMATCH", "Callback does not match a refund request");
        }
        if (request.paymentId() != null && !payment.paymentId().equals(request.paymentId())) {
            throw new BizException("CALLBACK_REFUND_MISMATCH", "Callback payment identifier is invalid");
        }
        return payment;
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
