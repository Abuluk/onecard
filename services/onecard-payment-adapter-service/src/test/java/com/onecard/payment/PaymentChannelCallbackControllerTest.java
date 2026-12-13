package com.onecard.payment;

import com.onecard.common.exception.BizException;
import com.onecard.payment.config.PaymentCallbackMetrics;
import com.onecard.payment.entity.PaymentCallbackEvent;
import com.onecard.payment.service.PaymentCallbackService;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"onecard.payment.callback.enabled=true"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PaymentChannelCallbackControllerTest {
    private static final String CHANNEL_ID = "ALIPAY_PRECREATE_DEV";
    private static final String PATH = "/api/payment-adapter/channel/v1/" + CHANNEL_ID + "/callbacks";

    @Autowired private MockMvc mvc;
    @Autowired private PaymentCallbackMetrics callbackMetrics;
    @Autowired private PrometheusMeterRegistry prometheus;
    @MockitoBean private PaymentCallbackService callbacks;

    @Test
    void exportsCallbackMetricsThroughThePrometheusRegistry() {
        callbackMetrics.recordSignatureCheck(CHANNEL_ID, "rejected");

        assertThat(prometheus.scrape())
                .contains("onecard_payment_callback_signature_checks_total")
                .contains("onecard_payment_callback_pending_events");
    }

    @Test
    void acceptsAlipayFormNotificationAndReturnsTheProviderAcknowledgement() throws Exception {
        String body = "notify_id=notify-1&sign_type=RSA2&sign=signature";
        when(callbacks.acceptAlipay(CHANNEL_ID, PATH, body)).thenReturn(new PaymentCallbackEvent(UUID.randomUUID(),
                CHANNEL_ID, "notify-1", com.onecard.payment.api.dto.PaymentCallbackEventType.PAYMENT,
                "alipay-trade-1", UUID.randomUUID(), null, new BigDecimal("0.01"),
                com.onecard.payment.api.dto.PaymentCreditCurrency.CNY, "SUCCESS", "a".repeat(64), "notify-1",
                "VERIFIED", "RECEIVED", Instant.now(), Instant.now()));

        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_FORM_URLENCODED).content(body))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
                .andExpect(content().string("success"));

        verify(callbacks).acceptAlipay(CHANNEL_ID, PATH, body);
    }

    @Test
    void rejectsNonPostCallbackRequestsAndUnmatchedPaths() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isForbidden());
        mvc.perform(post("/api/payment-adapter/unmatched")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).content("sign=invalid"))
                .andExpect(status().isForbidden());
    }

    @Test
    void passesAnInvalidSignatureToTheCallbackVerifierAndReturnsItsRejection() throws Exception {
        String body = "notify_id=notify-invalid&sign_type=RSA2&sign=invalid";
        doThrow(new BizException("CALLBACK_SIGNATURE_INVALID", "Alipay signature is invalid"))
                .when(callbacks).acceptAlipay(CHANNEL_ID, PATH, body);

        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_FORM_URLENCODED).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CALLBACK_SIGNATURE_INVALID"));

        verify(callbacks).acceptAlipay(CHANNEL_ID, PATH, body);
    }
}
