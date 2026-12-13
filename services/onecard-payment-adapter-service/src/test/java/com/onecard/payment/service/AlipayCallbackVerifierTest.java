package com.onecard.payment.service;

import com.alipay.api.internal.util.AlipaySignature;
import com.onecard.common.exception.BizException;
import com.onecard.payment.api.dto.PaymentCallbackEventType;
import com.onecard.payment.api.dto.PaymentEnvironment;
import com.onecard.payment.api.dto.PaymentProvider;
import com.onecard.payment.config.PaymentChannelProfile;
import com.onecard.payment.config.PaymentChannelProperties;
import com.onecard.payment.config.PaymentCallbackMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AlipayCallbackVerifierTest {
    private final PaymentChannelProperties properties = new PaymentChannelProperties();
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private String privateKey;
    private AlipayCallbackVerifier verifier;

    @BeforeEach
    void setUp() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keys = generator.generateKeyPair();
        privateKey = Base64.getEncoder().encodeToString(keys.getPrivate().getEncoded());
        properties.getAlipay().setAppId("sandbox-app");
        properties.getAlipay().setSellerId("sandbox-seller");
        properties.getAlipay().setAlipayPublicKey(Base64.getEncoder().encodeToString(keys.getPublic().getEncoded()));
        verifier = new AlipayCallbackVerifier(properties, new PaymentCallbackMetrics(meterRegistry));
    }

    @Test
    void verifiesNotificationAndNormalizesTheSignedTradeIdentity() throws Exception {
        Map<String, String> parameters = signedNotification();

        var callback = verifier.verifyAndNormalize(profile(), parameters, "form-body");

        assertThat(callback.eventId()).isEqualTo("notify-1");
        assertThat(callback.eventType()).isEqualTo(PaymentCallbackEventType.PAYMENT);
        assertThat(callback.merchantOrderNo()).isEqualTo("merchant-order-1");
        assertThat(callback.channelOrderNo()).isEqualTo("alipay-trade-1");
        assertThat(callback.amount()).isEqualTo("0.01");
        assertThat(callback.outcome()).isEqualTo("SUCCESS");
        assertThat(meterRegistry.counter("onecard.payment.callback.signature.checks", "channel_id",
                "ALIPAY_PRECREATE_DEV", "result", "verified").count()).isEqualTo(1);
    }

    @Test
    void rejectsTamperedAmountAndWrongMerchantAfterSignatureVerification() throws Exception {
        Map<String, String> tampered = signedNotification();
        tampered.put("total_amount", "1.00");
        assertThatThrownBy(() -> verifier.verifyAndNormalize(profile(), tampered, "form-body"))
                .isInstanceOf(BizException.class).hasMessageContaining("signature is invalid");
        assertThat(meterRegistry.counter("onecard.payment.callback.signature.checks", "channel_id",
                "ALIPAY_PRECREATE_DEV", "result", "rejected").count()).isEqualTo(1);

        Map<String, String> wrongMerchant = signedNotification();
        wrongMerchant.put("seller_id", "other-seller");
        resign(wrongMerchant);
        assertThatThrownBy(() -> verifier.verifyAndNormalize(profile(), wrongMerchant, "form-body"))
                .isInstanceOf(BizException.class).hasMessageContaining("seller_id does not match");
        assertThat(meterRegistry.counter("onecard.payment.callback.events", "channel_id",
                "ALIPAY_PRECREATE_DEV", "event_type", "PAYMENT", "result", "rejected").count())
                .isEqualTo(1);
    }

    @Test
    void rejectsNotificationSignedByAnUntrustedKey() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        properties.getAlipay().setAlipayPublicKey(
                Base64.getEncoder().encodeToString(generator.generateKeyPair().getPublic().getEncoded()));

        assertThatThrownBy(() -> verifier.verifyAndNormalize(profile(), signedNotification(), "form-body"))
                .isInstanceOf(BizException.class).hasMessageContaining("signature is invalid");
    }

    private Map<String, String> signedNotification() throws Exception {
        Map<String, String> parameters = new LinkedHashMap<>();
        parameters.put("notify_id", "notify-1");
        parameters.put("app_id", "sandbox-app");
        parameters.put("seller_id", "sandbox-seller");
        parameters.put("out_trade_no", "merchant-order-1");
        parameters.put("trade_no", "alipay-trade-1");
        parameters.put("total_amount", "0.01");
        parameters.put("trade_status", "TRADE_SUCCESS");
        parameters.put("sign_type", "RSA2");
        resign(parameters);
        return parameters;
    }

    private void resign(Map<String, String> parameters) throws Exception {
        String signContent = AlipaySignature.getSignCheckContentV1(new LinkedHashMap<>(parameters));
        parameters.put("sign", AlipaySignature.rsaSign(signContent, privateKey, StandardCharsets.UTF_8.name(), "RSA2"));
    }

    private static PaymentChannelProfile profile() {
        return new PaymentChannelProfile("ALIPAY_PRECREATE_DEV", PaymentProvider.ALIPAY, "ALIPAY_PRECREATE",
                PaymentEnvironment.SANDBOX, "https://sandbox.example.test/gateway.do", "sandbox-seller",
                "private-key-ref", "public-key-ref", "/callbacks", "QUERY_BY_ORDER_NO", "REFUND_BY_REQUEST_NO",
                "alipay-sandbox-v1", "0.01", "public-key-ref", "PROVIDER", true,
                "https://tunnel.example.net/callbacks");
    }
}
