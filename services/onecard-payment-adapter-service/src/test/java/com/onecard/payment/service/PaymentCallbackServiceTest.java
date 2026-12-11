package com.onecard.payment.service;

import com.alipay.api.internal.util.AlipaySignature;
import com.onecard.common.exception.BizException;
import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentChannelStatus;
import com.onecard.payment.api.dto.PaymentClearingStatus;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.api.dto.PaymentEnvironment;
import com.onecard.payment.api.dto.PaymentPlatformStatus;
import com.onecard.payment.api.dto.PaymentProvider;
import com.onecard.payment.api.dto.PaymentRefundStatus;
import com.onecard.payment.config.PaymentChannelProfile;
import com.onecard.payment.config.PaymentChannelProperties;
import com.onecard.payment.config.PaymentChannelRegistry;
import com.onecard.payment.entity.PaymentCallbackEvent;
import com.onecard.payment.entity.PaymentIntent;
import com.onecard.payment.mapper.PaymentCallbackMapper;
import com.onecard.payment.mapper.PaymentIntentMapper;
import com.onecard.payment.mapper.PaymentRefundMapper;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentCallbackServiceTest {
    private static final String CHANNEL_ID = "ALIPAY_PRECREATE_DEV";
    private static final String CALLBACK_PATH = "/api/payment-adapter/channel/v1/" + CHANNEL_ID + "/callbacks";
    private final PaymentChannelProperties properties = new PaymentChannelProperties();
    private final PaymentChannelRegistry channels = mock(PaymentChannelRegistry.class);
    private final PaymentCallbackMapper callbacks = mock(PaymentCallbackMapper.class);
    private final PaymentIntentMapper payments = mock(PaymentIntentMapper.class);
    private final PaymentRefundMapper refunds = mock(PaymentRefundMapper.class);
    private final AtomicReference<PaymentCallbackEvent> stored = new AtomicReference<>();
    private PaymentCallbackService service;
    private String privateKey;

    @BeforeEach
    void setUp() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keys = generator.generateKeyPair();
        privateKey = Base64.getEncoder().encodeToString(keys.getPrivate().getEncoded());
        properties.getCallback().setEnabled(true);
        properties.getAlipay().setAppId("sandbox-app");
        properties.getAlipay().setSellerId("sandbox-seller");
        properties.getAlipay().setAlipayPublicKey(Base64.getEncoder().encodeToString(keys.getPublic().getEncoded()));
        PaymentChannelProfile profile = profile();
        when(channels.requireEnabled(CHANNEL_ID)).thenReturn(profile);
        when(payments.findByChannelOrderNo(CHANNEL_ID, "merchant-order-1")).thenReturn(payment());
        when(callbacks.find(CHANNEL_ID, "notify-1")).thenAnswer(invocation -> stored.get());
        when(callbacks.findByNonce(CHANNEL_ID, "notify-1")).thenReturn(null);
        doAnswer(invocation -> {
            stored.set(invocation.getArgument(0));
            return null;
        }).when(callbacks).insert(any(PaymentCallbackEvent.class));
        service = new PaymentCallbackService(properties, channels,
                java.util.List.of(new AlipayCallbackVerifier(properties)), callbacks, payments, refunds);
    }

    @Test
    void storesSignedFormNotificationOnceAndBindsItToThePaymentIntent() throws Exception {
        String body = signedForm();

        PaymentCallbackEvent first = service.acceptAlipay(CHANNEL_ID, CALLBACK_PATH, body);
        PaymentCallbackEvent replay = service.acceptAlipay(CHANNEL_ID, CALLBACK_PATH, body);

        assertThat(first).isEqualTo(replay);
        assertThat(first.paymentId()).isEqualTo(payment().paymentId());
        assertThat(first.channelOrderNo()).isEqualTo("alipay-trade-1");
        assertThat(first.outcome()).isEqualTo("SUCCESS");
        assertThat(first.signatureStatus()).isEqualTo("VERIFIED");
        verify(callbacks).insert(any(PaymentCallbackEvent.class));
    }

    @Test
    void rejectsTamperedFormBeforePersistingIt() throws Exception {
        String body = signedForm().replace("total_amount=0.01", "total_amount=1.00");

        assertThatThrownBy(() -> service.acceptAlipay(CHANNEL_ID, CALLBACK_PATH, body))
                .isInstanceOf(BizException.class).hasMessageContaining("signature is invalid");
        assertThat(stored.get()).isNull();
    }

    private String signedForm() throws Exception {
        Map<String, String> parameters = new LinkedHashMap<>();
        parameters.put("notify_id", "notify-1");
        parameters.put("app_id", "sandbox-app");
        parameters.put("seller_id", "sandbox-seller");
        parameters.put("out_trade_no", "merchant-order-1");
        parameters.put("trade_no", "alipay-trade-1");
        parameters.put("total_amount", "0.01");
        parameters.put("trade_status", "TRADE_SUCCESS");
        parameters.put("sign_type", "RSA2");
        String content = AlipaySignature.getSignCheckContentV1(new LinkedHashMap<>(parameters));
        parameters.put("sign", AlipaySignature.rsaSign(content, privateKey, "UTF-8", "RSA2"));
        return parameters.entrySet().stream()
                .map(entry -> URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
                .collect(java.util.stream.Collectors.joining("&"));
    }

    private static PaymentChannelProfile profile() {
        return new PaymentChannelProfile(CHANNEL_ID, PaymentProvider.ALIPAY, "ALIPAY_PRECREATE",
                PaymentEnvironment.SANDBOX, "https://openapi-sandbox.dl.alipaydev.com/gateway.do",
                "sandbox-seller", "private-key-ref", "public-key-ref", CALLBACK_PATH, "QUERY_BY_ORDER_NO",
                "REFUND_BY_REQUEST_NO", "alipay-sandbox-v1", "0.01", "public-key-ref", "PROVIDER", true,
                "https://tunnel.example.net" + CALLBACK_PATH);
    }

    private static PaymentIntent payment() {
        Instant now = Instant.parse("2026-12-11T00:00:00Z");
        return new PaymentIntent(UUID.fromString("550e8400-e29b-41d4-a716-446655440010"), "operation-1",
                UUID.fromString("550e8400-e29b-41d4-a716-446655440000"), new BigDecimal("0.01"),
                PaymentCreditCurrency.CNY, CHANNEL_ID, "merchant-order-1", null, PaymentPlatformStatus.PENDING,
                PaymentChannelStatus.ACCEPTED, PaymentAccountStatus.NOT_SUBMITTED, PaymentRefundStatus.NOT_REQUESTED,
                PaymentClearingStatus.UNMATCHED, null, null, "a".repeat(64), now.plusSeconds(300), now, now);
    }
}
