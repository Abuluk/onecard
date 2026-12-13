package com.onecard.payment.service;

import com.alipay.api.AlipayApiException;
import com.alipay.api.AlipayClient;
import com.alipay.api.domain.AlipayTradePayModel;
import com.alipay.api.domain.AlipayTradePrecreateModel;
import com.alipay.api.domain.AlipayTradeQueryModel;
import com.alipay.api.domain.AlipayTradeCloseModel;
import com.alipay.api.domain.AlipayTradeRefundModel;
import com.alipay.api.domain.AlipayTradeFastpayRefundQueryModel;
import com.alipay.api.request.AlipayTradePayRequest;
import com.alipay.api.request.AlipayTradePrecreateRequest;
import com.alipay.api.request.AlipayTradeQueryRequest;
import com.alipay.api.request.AlipayTradeCloseRequest;
import com.alipay.api.request.AlipayTradeRefundRequest;
import com.alipay.api.request.AlipayTradeFastpayRefundQueryRequest;
import com.alipay.api.response.AlipayTradePayResponse;
import com.alipay.api.response.AlipayTradePrecreateResponse;
import com.alipay.api.response.AlipayTradeQueryResponse;
import com.alipay.api.response.AlipayTradeCloseResponse;
import com.alipay.api.response.AlipayTradeRefundResponse;
import com.alipay.api.response.AlipayTradeFastpayRefundQueryResponse;
import com.onecard.payment.api.dto.PaymentEnvironment;
import com.onecard.payment.api.dto.PaymentProvider;
import com.onecard.payment.api.dto.PaymentProviderOutcome;
import com.onecard.payment.config.AlipayClientFactory;
import com.onecard.payment.config.PaymentChannelProfile;
import com.onecard.payment.config.PaymentProviderMetrics;
import com.onecard.payment.entity.PaymentIntent;
import com.onecard.payment.entity.PaymentRefund;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class AlipayChannelAdapter implements PaymentProviderAdapter {
    private static final Logger LOG = LoggerFactory.getLogger(AlipayChannelAdapter.class);
    private static final String BARCODE_PRODUCT = "ALIPAY_BARCODE";
    private static final String PRECREATE_PRODUCT = "ALIPAY_PRECREATE";
    private final AlipayClientFactory clients;
    private final PaymentProviderMetrics metrics;

    public AlipayChannelAdapter(AlipayClientFactory clients, PaymentProviderMetrics metrics) {
        this.clients = clients;
        this.metrics = metrics;
    }

    @Override
    public boolean supports(PaymentChannelProfile profile) {
        return profile.provider() == PaymentProvider.ALIPAY
                && profile.environment() == PaymentEnvironment.SANDBOX
                && (BARCODE_PRODUCT.equals(profile.product()) || PRECREATE_PRODUCT.equals(profile.product()));
    }

    @Override
    public ProviderPaymentResult create(PaymentChannelProfile profile, PaymentIntent payment, String paymentAuthCode) {
        return measure(profile, "payment_create",
                () -> createProviderRequest(profile, payment, paymentAuthCode));
    }

    private ProviderPaymentResult createProviderRequest(PaymentChannelProfile profile, PaymentIntent payment,
            String paymentAuthCode) {
        if (!supports(profile)) throw new IllegalArgumentException("Unsupported Alipay channel profile");
        if (BARCODE_PRODUCT.equals(profile.product())) return payBarcode(profile, payment, paymentAuthCode);
        if (paymentAuthCode != null && !paymentAuthCode.isBlank()) {
            throw new IllegalArgumentException("Alipay precreate does not accept a buyer auth code");
        }
        return precreate(profile, payment);
    }

    @Override
    public ProviderPaymentResult query(PaymentChannelProfile profile, PaymentIntent payment) {
        return measure(profile, "payment_query", () -> queryProviderRequest(profile, payment));
    }

    private ProviderPaymentResult queryProviderRequest(PaymentChannelProfile profile, PaymentIntent payment) {
        AlipayTradeQueryModel model = new AlipayTradeQueryModel();
        if (payment.channelOrderNo() == null || payment.channelOrderNo().isBlank()) {
            model.setOutTradeNo(payment.merchantOrderNo());
        } else {
            model.setTradeNo(payment.channelOrderNo());
        }
        AlipayTradeQueryRequest request = new AlipayTradeQueryRequest();
        request.setBizModel(model);
        AlipayTradeQueryResponse response;
        try {
            response = clients.forProfile(profile).execute(request);
        } catch (AlipayApiException failure) {
            throw new IllegalStateException("Alipay trade query failed", failure);
        }
        if (response == null) throw new IllegalStateException("Alipay trade query returned no response");
        boolean precreateWaitingForScan = PRECREATE_PRODUCT.equals(profile.product())
                && endsWithCode(response.getSubCode(), "ACQ.TRADE_NOT_EXIST");
        PaymentProviderOutcome outcome = precreateWaitingForScan ? PaymentProviderOutcome.PENDING
                : queryOutcome(response);
        String normalizedCode = precreateWaitingForScan ? "PRECREATE_WAITING_FOR_SCAN"
                : providerCode(response.getSubCode(), response.getCode());
        return result(response.getTradeNo(), normalizedCode, outcome,
                response.getCode(), response.getTradeNo(), response.getTradeStatus());
    }

    @Override
    public ProviderPaymentResult close(PaymentChannelProfile profile, PaymentIntent payment) {
        return measure(profile, "payment_close", () -> closeProviderRequest(profile, payment));
    }

    private ProviderPaymentResult closeProviderRequest(PaymentChannelProfile profile, PaymentIntent payment) {
        AlipayTradeCloseModel model = new AlipayTradeCloseModel();
        if (payment.channelOrderNo() == null || payment.channelOrderNo().isBlank()) {
            model.setOutTradeNo(payment.merchantOrderNo());
        } else {
            model.setTradeNo(payment.channelOrderNo());
        }
        AlipayTradeCloseRequest request = new AlipayTradeCloseRequest();
        request.setBizModel(model);
        try {
            AlipayTradeCloseResponse response = clients.forProfile(profile).execute(request);
            if (response == null) throw new IllegalStateException("Alipay trade close returned no response");
            PaymentProviderOutcome outcome = response.isSuccess() ? PaymentProviderOutcome.CLOSED
                    : isUncertainCode(response.getCode(), response.getSubCode())
                            ? PaymentProviderOutcome.UNKNOWN : PaymentProviderOutcome.FAILED;
            return result(response.getTradeNo(), providerCode(response.getSubCode(), response.getCode()), outcome,
                    response.getCode(), response.getTradeNo(), response.getOutTradeNo());
        } catch (AlipayApiException failure) {
            throw new IllegalStateException("Alipay trade close outcome is unknown", failure);
        }
    }

    @Override
    public ProviderPaymentResult refund(PaymentChannelProfile profile, PaymentIntent payment,
            String refundRequestNo, java.math.BigDecimal amount) {
        return measure(profile, "refund_submit",
                () -> submitProviderRefund(profile, payment, refundRequestNo, amount));
    }

    private ProviderPaymentResult submitProviderRefund(PaymentChannelProfile profile, PaymentIntent payment,
            String refundRequestNo, java.math.BigDecimal amount) {
        if (refundRequestNo == null || refundRequestNo.isBlank() || refundRequestNo.length() > 64) {
            throw new IllegalArgumentException("Alipay refund request number must be 1..64 characters");
        }
        AlipayTradeRefundModel model = new AlipayTradeRefundModel();
        if (payment.channelOrderNo() == null || payment.channelOrderNo().isBlank()) {
            model.setOutTradeNo(payment.merchantOrderNo());
        } else {
            model.setTradeNo(payment.channelOrderNo());
        }
        model.setOutRequestNo(refundRequestNo);
        model.setRefundAmount(amount.toPlainString());
        model.setRefundReason("OneCard balance top-up refund");
        AlipayTradeRefundRequest request = new AlipayTradeRefundRequest();
        request.setBizModel(model);
        try {
            AlipayTradeRefundResponse response = clients.forProfile(profile).execute(request);
            if (response == null) throw new IllegalStateException("Alipay refund returned no response");
            PaymentProviderOutcome outcome = refundOutcome(response, amount);
            return result(null, providerCode(response.getSubCode(), response.getCode()), outcome,
                    response.getCode(), response.getRefundFee(), response.getTradeNo());
        } catch (AlipayApiException failure) {
            throw new IllegalStateException("Alipay refund outcome is unknown", failure);
        }
    }

    @Override
    public ProviderPaymentResult queryRefund(PaymentChannelProfile profile, PaymentIntent payment,
            PaymentRefund refund) {
        return measure(profile, "refund_query",
                () -> queryProviderRefund(profile, payment, refund));
    }

    private ProviderPaymentResult queryProviderRefund(PaymentChannelProfile profile, PaymentIntent payment,
            PaymentRefund refund) {
        AlipayTradeFastpayRefundQueryModel model = new AlipayTradeFastpayRefundQueryModel();
        if (payment.channelOrderNo() == null || payment.channelOrderNo().isBlank()) {
            model.setOutTradeNo(payment.merchantOrderNo());
        } else {
            model.setTradeNo(payment.channelOrderNo());
        }
        model.setOutRequestNo(refund.refundRequestNo());
        AlipayTradeFastpayRefundQueryRequest request = new AlipayTradeFastpayRefundQueryRequest();
        request.setBizModel(model);
        AlipayTradeFastpayRefundQueryResponse response;
        try {
            response = clients.forProfile(profile).execute(request);
        } catch (AlipayApiException failure) {
            throw new IllegalStateException("Alipay refund query failed", failure);
        }
        if (response == null) throw new IllegalStateException("Alipay refund query returned no response");
        PaymentProviderOutcome outcome = refundQueryOutcome(response);
        return result(null, providerCode(response.getErrorCode(), response.getCode()), outcome,
                response.getCode(), response.getOutRequestNo(), response.getRefundStatus(), response.getRefundAmount());
    }

    private ProviderPaymentResult measure(PaymentChannelProfile profile, String operation,
            Supplier<ProviderPaymentResult> providerCall) {
        ProviderPaymentResult result = metrics.measure(profile.channelId(), profile.product(), operation, providerCall);
        metrics.recordOutcome(profile.channelId(), profile.product(), operation, result.outcome().name());
        return result;
    }

    private ProviderPaymentResult payBarcode(PaymentChannelProfile profile, PaymentIntent payment,
            String paymentAuthCode) {
        if (paymentAuthCode == null || paymentAuthCode.isBlank()) {
            throw new IllegalArgumentException("Alipay barcode payment requires a buyer auth code");
        }
        AlipayTradePayModel model = new AlipayTradePayModel();
        model.setOutTradeNo(payment.merchantOrderNo());
        model.setTotalAmount(payment.amount().toPlainString());
        model.setSubject("OneCard balance top-up");
        model.setScene("bar_code");
        model.setAuthCode(paymentAuthCode);
        AlipayTradePayRequest request = new AlipayTradePayRequest();
        request.setBizModel(model);
        request.setNotifyUrl(profile.notifyUrl());
        LOG.info("alipay_payment_request channelId={} product={} outTradeNo={} notifyUrl={} asyncNotifyExpected=false",
                profile.channelId(), profile.product(), payment.merchantOrderNo(), profile.notifyUrl());
        try {
            AlipayTradePayResponse response = clients.forProfile(profile).execute(request);
            if (response == null) throw new IllegalStateException("Alipay barcode payment returned no response");
            PaymentProviderOutcome outcome = barcodeOutcome(response);
            return result(response.getTradeNo(), providerCode(response.getSubCode(), response.getCode()), outcome,
                    response.getCode(), response.getTradeNo(), response.getOutTradeNo());
        } catch (AlipayApiException failure) {
            throw new IllegalStateException("Alipay barcode payment outcome is unknown", failure);
        }
    }

    private ProviderPaymentResult precreate(PaymentChannelProfile profile, PaymentIntent payment) {
        AlipayTradePrecreateModel model = new AlipayTradePrecreateModel();
        model.setOutTradeNo(payment.merchantOrderNo());
        model.setTotalAmount(payment.amount().toPlainString());
        model.setSubject("OneCard balance top-up");
        AlipayTradePrecreateRequest request = new AlipayTradePrecreateRequest();
        request.setBizModel(model);
        request.setNotifyUrl(profile.notifyUrl());
        LOG.info("alipay_payment_request channelId={} product={} outTradeNo={} notifyUrl={} asyncNotifyExpected=true",
                profile.channelId(), profile.product(), payment.merchantOrderNo(), profile.notifyUrl());
        try {
            AlipayTradePrecreateResponse response = clients.forProfile(profile).execute(request);
            if (response == null) throw new IllegalStateException("Alipay precreate returned no response");
            PaymentProviderOutcome outcome = response.isSuccess() && response.getQrCode() != null
                    ? PaymentProviderOutcome.PENDING
                    : response.isSuccess() ? PaymentProviderOutcome.UNKNOWN : PaymentProviderOutcome.FAILED;
            return new ProviderPaymentResult(null, providerCode(response.getSubCode(), response.getCode()), outcome,
                    digest(response.getCode(), response.getOutTradeNo()), response.getQrCode());
        } catch (AlipayApiException failure) {
            throw new IllegalStateException("Alipay precreate outcome is unknown", failure);
        }
    }

    private static PaymentProviderOutcome barcodeOutcome(AlipayTradePayResponse response) {
        if (response.isSuccess() && response.getTradeNo() != null && !response.getTradeNo().isBlank()) {
            return PaymentProviderOutcome.SUCCEEDED;
        }
        if (isUncertainCode(response.getCode(), response.getSubCode())) return PaymentProviderOutcome.UNKNOWN;
        return PaymentProviderOutcome.FAILED;
    }

    private static PaymentProviderOutcome queryOutcome(AlipayTradeQueryResponse response) {
        if ("TRADE_SUCCESS".equals(response.getTradeStatus()) || "TRADE_FINISHED".equals(response.getTradeStatus())) {
            return PaymentProviderOutcome.SUCCEEDED;
        }
        if ("WAIT_BUYER_PAY".equals(response.getTradeStatus())) return PaymentProviderOutcome.PENDING;
        if ("TRADE_CLOSED".equals(response.getTradeStatus())) return PaymentProviderOutcome.CLOSED;
        if (isUncertainCode(response.getCode(), response.getSubCode())) return PaymentProviderOutcome.UNKNOWN;
        return response.isSuccess() ? PaymentProviderOutcome.UNKNOWN : PaymentProviderOutcome.FAILED;
    }

    private static PaymentProviderOutcome refundOutcome(AlipayTradeRefundResponse response,
            java.math.BigDecimal requestedAmount) {
        if (response.isSuccess() && "Y".equalsIgnoreCase(response.getFundChange())) {
            return PaymentProviderOutcome.SUCCEEDED;
        }
        if (response.isSuccess() && response.getRefundFee() != null) {
            try {
                if (new java.math.BigDecimal(response.getRefundFee()).compareTo(requestedAmount) == 0) {
                    return PaymentProviderOutcome.SUCCEEDED;
                }
            } catch (NumberFormatException invalidAmount) {
                return PaymentProviderOutcome.UNKNOWN;
            }
            return PaymentProviderOutcome.UNKNOWN;
        }
        if (isUncertainCode(response.getCode(), response.getSubCode())) return PaymentProviderOutcome.UNKNOWN;
        return PaymentProviderOutcome.FAILED;
    }

    private static PaymentProviderOutcome refundQueryOutcome(AlipayTradeFastpayRefundQueryResponse response) {
        if ("REFUND_SUCCESS".equals(response.getRefundStatus())) return PaymentProviderOutcome.SUCCEEDED;
        if (isUncertainCode(response.getCode(), response.getErrorCode())) return PaymentProviderOutcome.UNKNOWN;
        return response.isSuccess() ? PaymentProviderOutcome.UNKNOWN : PaymentProviderOutcome.FAILED;
    }

    private static boolean isUncertainCode(String code, String subCode) {
        return "10003".equals(code) || endsWithCode(subCode, "ACQ.SYSTEM_ERROR")
                || endsWithCode(subCode, "ACQ.TRADE_STATUS_ERROR")
                || endsWithCode(subCode, "ACQ.TRADE_NOT_EXIST")
                || endsWithCode(subCode, "accesscontrol.limited-by-app-api-access-count");
    }

    private static boolean endsWithCode(String value, String code) {
        return value != null && (value.equals(code) || value.endsWith("." + code));
    }

    private static String providerCode(String subCode, String code) {
        return subCode == null || subCode.isBlank() ? code : subCode;
    }

    private static ProviderPaymentResult result(String channelOrderNo, String providerCode,
            PaymentProviderOutcome outcome, String... responseFields) {
        return new ProviderPaymentResult(channelOrderNo, providerCode, outcome, digest(responseFields));
    }

    private static String digest(String... fields) {
        try {
            String value = String.join("|", fields);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
