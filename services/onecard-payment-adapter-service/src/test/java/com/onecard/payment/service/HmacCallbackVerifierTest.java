package com.onecard.payment.service;

import com.onecard.common.exception.BizException;
import com.onecard.payment.api.dto.PaymentEnvironment;
import com.onecard.payment.api.dto.PaymentProvider;
import com.onecard.payment.config.PaymentChannelProfile;
import com.onecard.payment.config.PaymentChannelProperties;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HmacCallbackVerifierTest {
    @Test
    void acceptsOnlyTimeBoundTestProfileHmacAndRejectsTampering() {
        String secret = "test-only-secret";
        String timestamp = "1797000000";
        String nonce = "nonce-1";
        String body = "{\"eventId\":\"event-1\"}";
        PaymentChannelProperties properties = new PaymentChannelProperties();
        properties.getCallback().setTimestampSkewSeconds(300);
        properties.getCallback().setTestOnlyHmacEnabled(true);
        properties.getCallback().setHmacSecrets(Map.of("ALIPAY_DEV", secret));
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("test");
        HmacCallbackVerifier verifier = new HmacCallbackVerifier(properties,
                Clock.fixed(Instant.ofEpochSecond(Long.parseLong(timestamp)), ZoneOffset.UTC), environment);
        PaymentChannelProfile profile = new PaymentChannelProfile("ALIPAY_DEV", PaymentProvider.ALIPAY,
                "ALIPAY_TEST_PRODUCT", PaymentEnvironment.SANDBOX, "endpoint", "merchant", "key", "certificate",
                "/callbacks", "query", "refund", "rule-v1", "0.01", "secret", "TEST_ONLY_HMAC_SHA256", true);
        String signature = HmacCallbackVerifier.sign(secret, timestamp, nonce, body);

        assertThatCode(() -> verifier.verify(profile, timestamp, nonce, signature, body)).doesNotThrowAnyException();
        assertThatThrownBy(() -> verifier.verify(profile, timestamp, nonce, signature, body + " "))
                .isInstanceOf(BizException.class).hasMessageContaining("signature is invalid");
    }

    @Test
    void refusesTestVerifierOutsideTestProfile() {
        PaymentChannelProperties properties = new PaymentChannelProperties();
        properties.getCallback().setTestOnlyHmacEnabled(true);
        PaymentChannelProfile profile = new PaymentChannelProfile("ALIPAY_DEV", PaymentProvider.ALIPAY,
                "ALIPAY_TEST_PRODUCT", PaymentEnvironment.SANDBOX, "endpoint", "merchant", "key", "certificate",
                "/callbacks", "query", "refund", "rule-v1", "0.01", "secret", "TEST_ONLY_HMAC_SHA256", true);
        HmacCallbackVerifier verifier = new HmacCallbackVerifier(properties, Clock.systemUTC(), new MockEnvironment());

        assertThatThrownBy(() -> verifier.verify(profile, "1797000000", "nonce", "signature", "body"))
                .isInstanceOf(BizException.class).hasMessageContaining("not configured");
    }

    @Test
    void rejectsAValidlySignedCallbackOutsideTheTimestampWindow() {
        String secret = "test-only-secret";
        String timestamp = "1797000000";
        String nonce = "nonce-1";
        String body = "{\"eventId\":\"event-1\"}";
        PaymentChannelProperties properties = new PaymentChannelProperties();
        properties.getCallback().setTimestampSkewSeconds(300);
        properties.getCallback().setTestOnlyHmacEnabled(true);
        properties.getCallback().setHmacSecrets(Map.of("ALIPAY_DEV", secret));
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("test");
        HmacCallbackVerifier verifier = new HmacCallbackVerifier(properties,
                Clock.fixed(Instant.ofEpochSecond(Long.parseLong(timestamp) + 301), ZoneOffset.UTC), environment);
        PaymentChannelProfile profile = new PaymentChannelProfile("ALIPAY_DEV", PaymentProvider.ALIPAY,
                "ALIPAY_TEST_PRODUCT", PaymentEnvironment.SANDBOX, "endpoint", "merchant", "key", "certificate",
                "/callbacks", "query", "refund", "rule-v1", "0.01", "secret", "TEST_ONLY_HMAC_SHA256", true);
        String signature = HmacCallbackVerifier.sign(secret, timestamp, nonce, body);

        assertThatThrownBy(() -> verifier.verify(profile, timestamp, nonce, signature, body))
                .isInstanceOf(BizException.class).hasMessageContaining("outside the accepted window");
    }
}
