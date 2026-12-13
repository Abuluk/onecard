package com.onecard.payment.service;

import com.alipay.api.AlipayClient;
import com.alipay.api.AlipayApiException;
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
import com.onecard.payment.api.dto.PaymentChannelStatus;
import com.onecard.payment.api.dto.PaymentClearingStatus;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.api.dto.PaymentEnvironment;
import com.onecard.payment.api.dto.PaymentPlatformStatus;
import com.onecard.payment.api.dto.PaymentProvider;
import com.onecard.payment.api.dto.PaymentProviderOutcome;
import com.onecard.payment.api.dto.PaymentRefundStatus;
import com.onecard.payment.config.AlipayClientFactory;
import com.onecard.payment.config.PaymentChannelProfile;
import com.onecard.payment.config.PaymentProviderMetrics;
import com.onecard.payment.entity.PaymentIntent;
import com.onecard.payment.entity.PaymentRefund;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AlipayChannelAdapterTest {
    private final AlipayClientFactory clients = mock(AlipayClientFactory.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final AlipayChannelAdapter adapter = new AlipayChannelAdapter(clients,
            new PaymentProviderMetrics(meterRegistry));

    @Test
    void sendsBarcodePaymentWithConfiguredNotifyUrlAndKeepsAuthCodeOutOfTheResult() throws Exception {
        AlipayClient client = mock(AlipayClient.class);
        when(clients.forProfile(barcodeProfile())).thenReturn(client);
        AlipayTradePayResponse response = new AlipayTradePayResponse();
        response.setCode("10000");
        response.setTradeNo("alipay-trade-1");
        when(client.execute(any(AlipayTradePayRequest.class))).thenReturn(response);

        PaymentProviderAdapter.ProviderPaymentResult result = adapter.create(barcodeProfile(), payment(),
                "28600000000000000000000000000001");

        ArgumentCaptor<AlipayTradePayRequest> requestCaptor = ArgumentCaptor.forClass(AlipayTradePayRequest.class);
        verify(client).execute(requestCaptor.capture());
        AlipayTradePayRequest request = requestCaptor.getValue();
        AlipayTradePayModel model = (AlipayTradePayModel) request.getBizModel();
        assertThat(request.getNotifyUrl()).isEqualTo(barcodeProfile().notifyUrl());
        assertThat(model.getAuthCode()).isEqualTo("28600000000000000000000000000001");
        assertThat(model.getOutTradeNo()).isEqualTo("merchant-order-1");
        assertThat(model.getTotalAmount()).isEqualTo("0.01");
        assertThat(model.getScene()).isEqualTo("bar_code");
        assertThat(result.outcome()).isEqualTo(PaymentProviderOutcome.SUCCEEDED);
        assertThat(result.channelOrderNo()).isEqualTo("alipay-trade-1");
        assertThat(result.responseDigest()).hasSize(64);
        assertThat(meterRegistry.counter("onecard.payment.provider.requests", "channel_id",
                barcodeProfile().channelId(), "product", barcodeProfile().product(), "operation", "payment_create",
                "result", "response").count())
                .isEqualTo(1);
        assertThat(meterRegistry.counter("onecard.payment.provider.outcomes", "channel_id",
                barcodeProfile().channelId(), "product", barcodeProfile().product(), "operation", "payment_create",
                "outcome", "SUCCEEDED").count()).isEqualTo(1);
    }

    @Test
    void rejectsBarcodePaymentWithoutAnEphemeralBuyerAuthCode() {
        assertThatThrownBy(() -> adapter.create(barcodeProfile(), payment(), null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("auth code");
    }

    @Test
    void precreatesAnAsyncNotificationOrderAndReturnsTheQrPayload() throws Exception {
        AlipayClient client = mock(AlipayClient.class);
        PaymentChannelProfile profile = precreateProfile();
        when(clients.forProfile(profile)).thenReturn(client);
        AlipayTradePrecreateResponse response = new AlipayTradePrecreateResponse();
        response.setCode("10000");
        response.setQrCode("https://qr.alipay.com/sandbox-order");
        when(client.execute(any(AlipayTradePrecreateRequest.class))).thenReturn(response);

        PaymentProviderAdapter.ProviderPaymentResult result = adapter.create(profile, payment(), null);

        ArgumentCaptor<AlipayTradePrecreateRequest> requestCaptor = ArgumentCaptor.forClass(AlipayTradePrecreateRequest.class);
        verify(client).execute(requestCaptor.capture());
        AlipayTradePrecreateRequest request = requestCaptor.getValue();
        AlipayTradePrecreateModel model = (AlipayTradePrecreateModel) request.getBizModel();
        assertThat(request.getNotifyUrl()).isEqualTo(profile.notifyUrl());
        assertThat(model.getOutTradeNo()).isEqualTo("merchant-order-1");
        assertThat(model.getTotalAmount()).isEqualTo("0.01");
        assertThat(result.outcome()).isEqualTo(PaymentProviderOutcome.PENDING);
        assertThat(result.paymentPayload()).isEqualTo("https://qr.alipay.com/sandbox-order");
    }

    @Test
    void queriesByProviderTradeNumberWhenAvailable() throws Exception {
        AlipayClient client = mock(AlipayClient.class);
        when(clients.forProfile(barcodeProfile())).thenReturn(client);
        AlipayTradeQueryResponse response = new AlipayTradeQueryResponse();
        response.setCode("10000");
        response.setTradeNo("alipay-trade-1");
        response.setTradeStatus("TRADE_SUCCESS");
        when(client.execute(any(AlipayTradeQueryRequest.class))).thenReturn(response);

        PaymentProviderAdapter.ProviderPaymentResult result = adapter.query(barcodeProfile(),
                paymentWithChannelOrderNo("alipay-trade-1"));

        ArgumentCaptor<AlipayTradeQueryRequest> requestCaptor = ArgumentCaptor.forClass(AlipayTradeQueryRequest.class);
        verify(client).execute(requestCaptor.capture());
        AlipayTradeQueryModel model = (AlipayTradeQueryModel) requestCaptor.getValue().getBizModel();
        assertThat(model.getTradeNo()).isEqualTo("alipay-trade-1");
        assertThat(model.getOutTradeNo()).isNull();
        assertThat(result.platformStatus()).isEqualTo(PaymentPlatformStatus.SUCCEEDED);
        assertThat(result.channelStatus()).isEqualTo(PaymentChannelStatus.SUCCEEDED);
        assertThat(meterRegistry.counter("onecard.payment.provider.requests", "channel_id",
                barcodeProfile().channelId(), "product", barcodeProfile().product(), "operation", "payment_query",
                "result", "response").count())
                .isEqualTo(1);
        assertThat(meterRegistry.timer("onecard.payment.provider.request.duration", "channel_id",
                barcodeProfile().channelId(), "product", barcodeProfile().product(), "operation", "payment_query",
                "result", "response").count())
                .isEqualTo(1);
        assertThat(meterRegistry.counter("onecard.payment.provider.outcomes", "channel_id",
                barcodeProfile().channelId(), "product", barcodeProfile().product(), "operation", "payment_query",
                "outcome", "SUCCEEDED").count()).isEqualTo(1);
    }

    @Test
    void recordsProviderRequestErrors() throws Exception {
        AlipayClient client = mock(AlipayClient.class);
        when(clients.forProfile(barcodeProfile())).thenReturn(client);
        when(client.execute(any(AlipayTradeQueryRequest.class))).thenThrow(new AlipayApiException("timeout"));

        assertThatThrownBy(() -> adapter.query(barcodeProfile(), payment()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("trade query failed");

        assertThat(meterRegistry.counter("onecard.payment.provider.requests", "channel_id",
                barcodeProfile().channelId(), "product", barcodeProfile().product(), "operation", "payment_query",
                "result", "error").count())
                .isEqualTo(1);
        assertThat(meterRegistry.timer("onecard.payment.provider.request.duration", "channel_id",
                barcodeProfile().channelId(), "product", barcodeProfile().product(), "operation", "payment_query",
                "result", "error").count())
                .isEqualTo(1);
    }

    @Test
    void treatsPrefixedProviderSystemErrorsAsUnknown() throws Exception {
        AlipayClient client = mock(AlipayClient.class);
        when(clients.forProfile(barcodeProfile())).thenReturn(client);
        AlipayTradeQueryResponse response = new AlipayTradeQueryResponse();
        response.setCode("40004");
        response.setSubCode("aop.ACQ.SYSTEM_ERROR");
        when(client.execute(any(AlipayTradeQueryRequest.class))).thenReturn(response);

        PaymentProviderAdapter.ProviderPaymentResult result = adapter.query(barcodeProfile(), payment());

        assertThat(result.outcome()).isEqualTo(PaymentProviderOutcome.UNKNOWN);
    }

    @Test
    void treatsAnApplicationRateLimitResponseAsUnknownForProviderReconciliation() throws Exception {
        AlipayClient client = mock(AlipayClient.class);
        when(clients.forProfile(barcodeProfile())).thenReturn(client);
        AlipayTradePayResponse response = new AlipayTradePayResponse();
        response.setCode("20000");
        response.setSubCode("accesscontrol.limited-by-app-api-access-count");
        when(client.execute(any(AlipayTradePayRequest.class))).thenReturn(response);

        PaymentProviderAdapter.ProviderPaymentResult result = adapter.create(barcodeProfile(), payment(),
                "28600000000000000000000000000001");

        assertThat(result.outcome()).isEqualTo(PaymentProviderOutcome.UNKNOWN);
        assertThat(result.providerCode()).isEqualTo("accesscontrol.limited-by-app-api-access-count");
    }

    @Test
    void treatsAnUnscannedPrecreateOrderAsPendingWhenAlipayHasNotCreatedTheTradeYet() throws Exception {
        AlipayClient client = mock(AlipayClient.class);
        PaymentChannelProfile profile = precreateProfile();
        when(clients.forProfile(profile)).thenReturn(client);
        AlipayTradeQueryResponse response = new AlipayTradeQueryResponse();
        response.setCode("40004");
        response.setSubCode("aop.ACQ.TRADE_NOT_EXIST");
        when(client.execute(any(AlipayTradeQueryRequest.class))).thenReturn(response);

        PaymentProviderAdapter.ProviderPaymentResult result = adapter.query(profile, payment());

        assertThat(result.outcome()).isEqualTo(PaymentProviderOutcome.PENDING);
        assertThat(result.providerCode()).isEqualTo("PRECREATE_WAITING_FOR_SCAN");
    }

    @Test
    void closesAnUnpaidTradeUsingItsProviderTradeNumber() throws Exception {
        AlipayClient client = mock(AlipayClient.class);
        when(clients.forProfile(barcodeProfile())).thenReturn(client);
        AlipayTradeCloseResponse response = new AlipayTradeCloseResponse();
        response.setCode("10000");
        response.setTradeNo("alipay-trade-1");
        when(client.execute(any(AlipayTradeCloseRequest.class))).thenReturn(response);

        PaymentProviderAdapter.ProviderPaymentResult result = adapter.close(barcodeProfile(),
                paymentWithChannelOrderNo("alipay-trade-1"));

        ArgumentCaptor<AlipayTradeCloseRequest> requestCaptor = ArgumentCaptor.forClass(AlipayTradeCloseRequest.class);
        verify(client).execute(requestCaptor.capture());
        AlipayTradeCloseModel model = (AlipayTradeCloseModel) requestCaptor.getValue().getBizModel();
        assertThat(model.getTradeNo()).isEqualTo("alipay-trade-1");
        assertThat(model.getOutTradeNo()).isNull();
        assertThat(result.outcome()).isEqualTo(PaymentProviderOutcome.CLOSED);
    }

    @Test
    void treatsUncertainCloseResponsesAsUnknownForFollowUpQuery() throws Exception {
        AlipayClient client = mock(AlipayClient.class);
        when(clients.forProfile(barcodeProfile())).thenReturn(client);
        AlipayTradeCloseResponse response = new AlipayTradeCloseResponse();
        response.setCode("40004");
        response.setSubCode("aop.ACQ.TRADE_STATUS_ERROR");
        when(client.execute(any(AlipayTradeCloseRequest.class))).thenReturn(response);

        assertThat(adapter.close(barcodeProfile(), payment()).outcome())
                .isEqualTo(PaymentProviderOutcome.UNKNOWN);
    }

    @Test
    void keepsDefiniteCloseRejectionsDistinctFromUnknownProviderResults() throws Exception {
        AlipayClient client = mock(AlipayClient.class);
        when(clients.forProfile(barcodeProfile())).thenReturn(client);
        AlipayTradeCloseResponse response = new AlipayTradeCloseResponse();
        response.setCode("40004");
        response.setSubCode("ACQ.INVALID_PARAMETER");
        when(client.execute(any(AlipayTradeCloseRequest.class))).thenReturn(response);

        assertThat(adapter.close(barcodeProfile(), payment()).outcome())
                .isEqualTo(PaymentProviderOutcome.FAILED);
    }

    @Test
    void submitsRefundWithTheStableRequestNumberAndExactAmount() throws Exception {
        AlipayClient client = mock(AlipayClient.class);
        when(clients.forProfile(barcodeProfile())).thenReturn(client);
        AlipayTradeRefundResponse response = new AlipayTradeRefundResponse();
        response.setCode("10000");
        response.setFundChange("Y");
        when(client.execute(any(AlipayTradeRefundRequest.class))).thenReturn(response);

        PaymentProviderAdapter.ProviderPaymentResult result = adapter.refund(barcodeProfile(),
                paymentWithChannelOrderNo("alipay-trade-1"), "refund-request-1", new BigDecimal("0.01"));

        ArgumentCaptor<AlipayTradeRefundRequest> requestCaptor = ArgumentCaptor.forClass(AlipayTradeRefundRequest.class);
        verify(client).execute(requestCaptor.capture());
        AlipayTradeRefundModel model = (AlipayTradeRefundModel) requestCaptor.getValue().getBizModel();
        assertThat(model.getTradeNo()).isEqualTo("alipay-trade-1");
        assertThat(model.getOutRequestNo()).isEqualTo("refund-request-1");
        assertThat(model.getRefundAmount()).isEqualTo("0.01");
        assertThat(result.outcome()).isEqualTo(PaymentProviderOutcome.SUCCEEDED);
    }

    @Test
    void confirmsRefundOnlyWhenProviderRefundStatusIsSuccessful() throws Exception {
        AlipayClient client = mock(AlipayClient.class);
        when(clients.forProfile(barcodeProfile())).thenReturn(client);
        AlipayTradeFastpayRefundQueryResponse response = new AlipayTradeFastpayRefundQueryResponse();
        response.setCode("10000");
        response.setRefundStatus("REFUND_SUCCESS");
        response.setOutRequestNo("refund-request-1");
        when(client.execute(any(AlipayTradeFastpayRefundQueryRequest.class))).thenReturn(response);

        PaymentProviderAdapter.ProviderPaymentResult result = adapter.queryRefund(barcodeProfile(), payment(),
                refund());

        ArgumentCaptor<AlipayTradeFastpayRefundQueryRequest> requestCaptor = ArgumentCaptor.forClass(
                AlipayTradeFastpayRefundQueryRequest.class);
        verify(client).execute(requestCaptor.capture());
        AlipayTradeFastpayRefundQueryModel model = (AlipayTradeFastpayRefundQueryModel) requestCaptor.getValue().getBizModel();
        assertThat(model.getOutTradeNo()).isEqualTo("merchant-order-1");
        assertThat(model.getOutRequestNo()).isEqualTo("refund-request-1");
        assertThat(result.outcome()).isEqualTo(PaymentProviderOutcome.SUCCEEDED);

        response.setRefundStatus(null);
        assertThat(adapter.queryRefund(barcodeProfile(), payment(), refund()).outcome())
                .isEqualTo(PaymentProviderOutcome.UNKNOWN);
    }

    private static PaymentChannelProfile barcodeProfile() {
        return profile("ALIPAY_BARCODE", "ALIPAY_DEV");
    }

    private static PaymentChannelProfile precreateProfile() {
        return profile("ALIPAY_PRECREATE", "ALIPAY_PRECREATE_DEV");
    }

    private static PaymentChannelProfile profile(String product, String channelId) {
        return new PaymentChannelProfile(channelId, PaymentProvider.ALIPAY, product, PaymentEnvironment.SANDBOX,
                "https://openapi-sandbox.dl.alipaydev.com/gateway.do", "seller", "key-ref", "public-key-ref",
                "/api/payment-adapter/channel/v1/" + channelId + "/callbacks", "QUERY_BY_ORDER_NO",
                "REFUND_BY_REQUEST_NO", "alipay-sandbox-v1", "0.01", "public-key-ref", "PROVIDER", true,
                "https://tunnel.example.net/api/payment-adapter/channel/v1/" + channelId + "/callbacks");
    }

    private static PaymentIntent payment() {
        Instant now = Instant.parse("2026-12-11T00:00:00Z");
        return new PaymentIntent(UUID.randomUUID(), "operation-1", UUID.randomUUID(), new BigDecimal("0.01"),
                PaymentCreditCurrency.CNY, "ALIPAY_DEV", "merchant-order-1", null, PaymentPlatformStatus.SUBMITTING,
                PaymentChannelStatus.NOT_SUBMITTED, com.onecard.payment.api.dto.PaymentAccountStatus.NOT_SUBMITTED,
                PaymentRefundStatus.NOT_REQUESTED, PaymentClearingStatus.UNMATCHED, null, null, "a".repeat(64),
                now.plusSeconds(300), now, now);
    }

    private static PaymentIntent paymentWithChannelOrderNo(String channelOrderNo) {
        PaymentIntent value = payment();
        return new PaymentIntent(value.paymentId(), value.operationId(), value.accountId(), value.amount(),
                value.currency(), value.channelId(), value.merchantOrderNo(), channelOrderNo, value.platformStatus(),
                value.channelStatus(), value.accountStatus(), value.refundStatus(), value.clearingStatus(),
                value.accountJournalId(), value.failureCode(), value.requestDigest(), value.expiresAt(),
                value.createdAt(), value.updatedAt());
    }

    private static PaymentRefund refund() {
        Instant now = Instant.parse("2026-12-11T00:00:00Z");
        return new PaymentRefund(UUID.randomUUID(), payment().paymentId(), "refund-request-1",
                new BigDecimal("0.01"), PaymentCreditCurrency.CNY,
                com.onecard.payment.api.dto.PaymentRefundStatus.REFUND_PENDING,
                com.onecard.payment.api.dto.PaymentAccountStatus.NOT_SUBMITTED, null, null,
                "sandbox test", now, now);
    }
}
