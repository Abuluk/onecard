package com.onecard.payment.service;

import com.onecard.common.exception.BizException;
import com.onecard.payment.api.dto.ChannelCallbackDTO;
import com.onecard.payment.config.PaymentChannelProfile;
import com.onecard.payment.config.PaymentChannelProperties;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;
import org.springframework.core.env.Environment;
import org.springframework.beans.factory.annotation.Autowired;

@Component
public class HmacCallbackVerifier implements PaymentCallbackVerifier {
    private final PaymentChannelProperties properties;
    private final Clock clock;
    private final Environment environment;

    @Autowired
    public HmacCallbackVerifier(PaymentChannelProperties properties, Environment environment) {
        this(properties, Clock.systemUTC(), environment);
    }

    HmacCallbackVerifier(PaymentChannelProperties properties, Clock clock, Environment environment) {
        this.properties = properties;
        this.clock = clock;
        this.environment = environment;
    }

    @Override
    public boolean supports(PaymentChannelProfile profile) {
        return "TEST_ONLY_HMAC_SHA256".equals(profile.signatureMode())
                && properties.getCallback().isTestOnlyHmacEnabled()
                && environment.acceptsProfiles(org.springframework.core.env.Profiles.of("test"));
    }

    @Override
    public ChannelCallbackDTO verifyAndNormalize(PaymentChannelProfile profile, String timestamp, String nonce,
            String signature, String rawBody) {
        verify(profile, timestamp, nonce, signature, rawBody);
        try {
            return tools.jackson.databind.json.JsonMapper.builder().build().readValue(rawBody, ChannelCallbackDTO.class);
        } catch (Exception invalidPayload) {
            throw new BizException("CALLBACK_PAYLOAD_INVALID", "Test callback payload is invalid");
        }
    }

    public void verify(PaymentChannelProfile profile, String timestamp, String nonce, String signature, String rawBody) {
        if (!supports(profile)) {
            throw new BizException("CALLBACK_SIGNATURE_UNSUPPORTED", "Provider callback verifier is not configured");
        }
        if (timestamp == null || nonce == null || signature == null || nonce.isBlank()) {
            throw new BizException("CALLBACK_SIGNATURE_INVALID", "Callback signature headers are required");
        }
        long epochSeconds;
        try {
            epochSeconds = Long.parseLong(timestamp);
        } catch (NumberFormatException invalidTimestamp) {
            throw new BizException("CALLBACK_SIGNATURE_INVALID", "Callback timestamp is invalid");
        }
        long skew;
        try {
            skew = Math.abs(Math.subtractExact(clock.instant().getEpochSecond(), epochSeconds));
        } catch (ArithmeticException invalidTimestamp) {
            throw new BizException("CALLBACK_TIMESTAMP_INVALID", "Callback timestamp is invalid");
        }
        if (skew > properties.getCallback().getTimestampSkewSeconds()) {
            throw new BizException("CALLBACK_EXPIRED", "Callback timestamp is outside the accepted window");
        }
        String secret = properties.getCallback().getHmacSecrets().get(profile.channelId());
        if (secret == null || secret.isBlank()) throw new BizException("CALLBACK_SECRET_MISSING", "Callback secret is not configured");
        String expected = sign(secret, timestamp, nonce, rawBody);
        String supplied = signature.startsWith("sha256=") ? signature.substring("sha256=".length()) : signature;
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII), supplied.getBytes(StandardCharsets.US_ASCII))) {
            throw new BizException("CALLBACK_SIGNATURE_INVALID", "Callback signature is invalid");
        }
    }

    public static String sign(String secret, String timestamp, String nonce, String rawBody) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal((timestamp + "\n" + nonce + "\n" + rawBody)
                    .getBytes(StandardCharsets.UTF_8)));
        } catch (Exception failure) {
            throw new IllegalStateException("HMAC-SHA256 is unavailable", failure);
        }
    }
}
