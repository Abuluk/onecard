package com.onecard.payment;

import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentChannelStatus;
import com.onecard.payment.api.dto.PaymentClearingStatus;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.api.dto.PaymentPlatformStatus;
import com.onecard.payment.api.dto.PaymentRefundStatus;
import com.onecard.payment.entity.PaymentIntent;
import com.onecard.payment.service.PaymentIntentService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "onecard.payment.api.enabled=true",
        "onecard.security.issuer-uri=http://issuer.test",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:1/jwks"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RechargeSelfServiceApiTest {
    private static final String ORDER_ID = "c80e49b5-116a-4fa8-ab0e-a1192ee9713f";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder paymentAdapterJwtDecoder;

    @MockitoBean
    private PaymentIntentService payments;

    @Test
    void listsOnlyTheAuthenticatedAccountsRechargeOrders() throws Exception {
        UUID accountId = UUID.fromString("e1181ff6-f2f2-41fe-81b4-238049903425");
        Instant now = Instant.parse("2026-12-18T09:00:00Z");
        when(paymentAdapterJwtDecoder.decode("user"))
                .thenReturn(Jwt.withTokenValue("user").header("alg", "none").subject(accountId.toString())
                        .claim("realm_access", Map.of("roles", List.of("onecard-user")))
                        .issuedAt(now).expiresAt(now.plusSeconds(60)).build());
        when(payments.listByAccountId(accountId, 0, 20)).thenReturn(List.of(order(accountId, now)));
        when(payments.countByAccountId(accountId)).thenReturn(1L);

        mockMvc.perform(get("/api/payments/v1/me/recharge-orders?page=0&size=20")
                        .header("Authorization", "Bearer user"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].orderId").value(ORDER_ID))
                .andExpect(jsonPath("$.data.items[0].status").value("PENDING"))
                .andExpect(jsonPath("$.data.totalElements").value(1));

        verify(payments).listByAccountId(accountId, 0, 20);
        verify(payments).countByAccountId(accountId);
    }

    private static PaymentIntent order(UUID accountId, Instant now) {
        return new PaymentIntent(UUID.fromString(ORDER_ID), "recharge-operation-100", accountId,
                new BigDecimal("100.00"), PaymentCreditCurrency.CNY, "ALIPAY_PRECREATE_DEV", "merchant-order-100",
                "alipay-trade-100", PaymentPlatformStatus.PENDING, PaymentChannelStatus.ACCEPTED,
                PaymentAccountStatus.NOT_SUBMITTED, PaymentRefundStatus.NOT_REQUESTED,
                PaymentClearingStatus.UNMATCHED, null, null, "a".repeat(64), now.plusSeconds(900), now, now, null);
    }
}
