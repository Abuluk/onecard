package com.onecard.payment;

import com.onecard.payment.entity.PaymentCallbackEvent;
import com.onecard.payment.service.PaymentCallbackService;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"onecard.payment.callback.enabled=true"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PaymentChannelCallbackControllerTest {
    private static final String CHANNEL_ID = "ALIPAY_PRECREATE_DEV";
    private static final String PATH = "/api/payment-adapter/channel/v1/" + CHANNEL_ID + "/callbacks";

    @Autowired private MockMvc mvc;
    @MockitoBean private PaymentCallbackService callbacks;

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
}
