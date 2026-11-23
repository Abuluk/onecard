package com.onecard.payment;

import com.onecard.payment.entity.PaymentCredit;
import com.onecard.payment.service.PaymentCreditService;
import java.math.BigDecimal;
import java.time.Instant;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"onecard.payment.api.enabled=true", "onecard.payment.api.allowed-clients=channel-service",
        "onecard.security.issuer-uri=http://issuer.test", "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:1/jwks"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PaymentCreditApiTest {
    @Autowired private MockMvc mvc;
    @MockitoBean private PaymentCreditService service;
    @MockitoBean private JwtDecoder paymentAdapterJwtDecoder;

    @Test
    void keepsActuatorHealthAvailableWhenTheInternalApiIsEnabled() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void confirmationRequiresPaymentScopeAndAllowlistedClient() throws Exception {
        when(paymentAdapterJwtDecoder.decode("allowed"))
                .thenReturn(token("channel-service", "onecard.payment.credit.confirm"));
        when(paymentAdapterJwtDecoder.decode("wrong-scope"))
                .thenReturn(token("channel-service", "other"));
        when(paymentAdapterJwtDecoder.decode("wrong-client"))
                .thenReturn(token("other", "onecard.payment.credit.confirm"));
        UUID accountId = UUID.randomUUID();
        when(service.submit(any())).thenReturn(new PaymentCredit("credit-1", accountId, new BigDecimal("5.00"),
                com.onecard.payment.api.dto.PaymentCreditCurrency.CNY, "AGGREGATOR", "payment-1",
                PaymentCredit.State.ACCOUNT_UNKNOWN, null, "CREDIT_PENDING"));
        String path = "/api/payment-adapter/internal/v1/credits/confirmed";
        String body = "{\"operationId\":\"credit-1\",\"accountId\":\"" + accountId
                + "\",\"amount\":\"5.00\",\"currency\":\"CNY\",\"sourceType\":\"AGGREGATOR\",\"sourceRef\":\"payment-1\"}";

        for (String bearer : new String[] {"wrong-scope", "wrong-client"}) {
            mvc.perform(post(path).header("Authorization", "Bearer " + bearer).contentType("application/json").content(body))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(post(path).header("Authorization", "Bearer allowed").contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.state").value("ACCOUNT_UNKNOWN"));
    }

    private static Jwt token(String client, String scope) {
        return Jwt.withTokenValue("token").header("alg", "RS256").subject("service")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).claim("azp", client).claim("scope", scope).build();
    }
}
