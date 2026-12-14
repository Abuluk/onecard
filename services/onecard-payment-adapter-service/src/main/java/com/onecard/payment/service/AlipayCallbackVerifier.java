package com.onecard.payment.service;

import com.alipay.api.internal.util.AlipaySignature;
import com.onecard.common.exception.BizException;
import com.onecard.payment.api.dto.ChannelCallbackDTO;
import com.onecard.payment.api.dto.PaymentCallbackEventType;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.api.dto.PaymentEnvironment;
import com.onecard.payment.api.dto.PaymentProvider;
import com.onecard.payment.config.PaymentChannelProfile;
import com.onecard.payment.config.PaymentChannelProperties;
import com.onecard.payment.config.PaymentCallbackMetrics;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class AlipayCallbackVerifier implements PaymentCallbackVerifier {
    private static final Logger LOG = LoggerFactory.getLogger(AlipayCallbackVerifier.class);
    private final PaymentChannelProperties properties;
    private final PaymentCallbackMetrics metrics;

    public AlipayCallbackVerifier(PaymentChannelProperties properties, PaymentCallbackMetrics metrics) {
        this.properties = properties;
        this.metrics = metrics;
    }

    @Override
    public boolean supports(PaymentChannelProfile profile) {
        return profile.provider() == PaymentProvider.ALIPAY
                && profile.environment() == PaymentEnvironment.SANDBOX
                && "PROVIDER".equals(profile.signatureMode());
    }

    @Override
    public ChannelCallbackDTO verifyAndNormalize(PaymentChannelProfile profile, String timestamp,
            String nonce, String signature, String rawBody) {
        throw new BizException("CALLBACK_SIGNATURE_INVALID", "Alipay notification must use form parameters");
    }

    @Override
    public ChannelCallbackDTO verifyAndNormalize(PaymentChannelProfile profile,
            Map<String, String> parameters, String rawBody) {
        if (!supports(profile)) {
            throw new BizException("CALLBACK_SIGNATURE_UNSUPPORTED", "Alipay callback verifier is not configured");
        }
        String signature = parameters.get("sign");
        String signatureType = parameters.get("sign_type");
        String publicKey = properties.getAlipay().getAlipayPublicKey();
        if (signature == null || signature.isBlank() || !"RSA2".equals(signatureType)
                || publicKey.isBlank()) {
            metrics.recordSignatureCheck(profile.channelId(), "rejected");
            throw new BizException("CALLBACK_SIGNATURE_INVALID", "Alipay notification signature is missing or unsupported");
        }
        boolean signatureValid;
        try {
            signatureValid = AlipaySignature.rsaCheckV1(parameters, publicKey, "UTF-8", "RSA2");
        } catch (Exception invalidSignature) {
            metrics.recordSignatureCheck(profile.channelId(), "rejected");
            throw new BizException("CALLBACK_SIGNATURE_INVALID", "Alipay notification signature is invalid");
        }
        metrics.recordSignatureCheck(profile.channelId(), signatureValid ? "verified" : "rejected");
        if (!signatureValid) {
            throw new BizException("CALLBACK_SIGNATURE_INVALID", "Alipay notification signature is invalid");
        }
        try {
            requireMatch(profile.channelId(), properties.getAlipay().getAppId(), parameters.get("app_id"), "app_id");
            requireMatch(profile.channelId(), properties.getAlipay().getSellerId(), parameters.get("seller_id"), "seller_id");

            String eventId = required(parameters, "notify_id");
            String merchantOrderNo = required(parameters, "out_trade_no");
            String tradeNo = required(parameters, "trade_no");
            String amount = required(parameters, "total_amount");
            String outcome = switch (required(parameters, "trade_status")) {
                case "TRADE_SUCCESS", "TRADE_FINISHED" -> "SUCCESS";
                case "WAIT_BUYER_PAY" -> "PENDING";
                case "TRADE_CLOSED" -> "FAILED";
                default -> throw new BizException("CALLBACK_STATUS_INVALID", "Alipay notification trade status is invalid");
            };
            return new ChannelCallbackDTO(eventId, profile.channelId(), PaymentCallbackEventType.PAYMENT,
                    tradeNo, null, null, amount, PaymentCreditCurrency.CNY, outcome, merchantOrderNo);
        } catch (BizException rejection) {
            metrics.recordEvent(profile.channelId(), PaymentCallbackEventType.PAYMENT, "rejected");
            throw rejection;
        }
    }

    private static void requireMatch(String channelId, String expected, String supplied, String field) {
        if (expected == null || expected.isBlank() || supplied == null
                || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                        supplied.getBytes(StandardCharsets.UTF_8))) {
            LOG.warn("alipay_callback_merchant_mismatch channelId={} field={}", channelId, field);
            throw new BizException("CALLBACK_MERCHANT_MISMATCH", "Alipay notification " + field + " does not match");
        }
    }

    private static String required(Map<String, String> parameters, String field) {
        String value = parameters.get(field);
        if (value == null || value.isBlank()) {
            throw new BizException("CALLBACK_PAYLOAD_INVALID", "Alipay notification is missing a required field");
        }
        return value;
    }
}
