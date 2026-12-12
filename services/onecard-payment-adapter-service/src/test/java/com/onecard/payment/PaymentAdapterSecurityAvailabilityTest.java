package com.onecard.payment;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"onecard.payment.api.enabled=false",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:1/jwks"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PaymentAdapterSecurityAvailabilityTest {
    @Autowired private MockMvc mvc;

    @Test
    void exposesHealthForContainerProbesWhenTheInternalApiIsDisabled() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void deniesApplicationRequestsWhenTheInternalApiIsDisabled() throws Exception {
        mvc.perform(get("/api/payment-adapter/internal/v1/credits/credit-1"))
                .andExpect(status().isForbidden());
    }

    @Test
    void deniesCloseRequestsWhenTheInternalApiIsDisabled() throws Exception {
        mvc.perform(post("/api/payment-adapter/internal/v1/payments/550e8400-e29b-41d4-a716-446655440010/close"))
                .andExpect(status().isForbidden());
    }

    @Test
    void deniesProviderQueryRequestsWhenTheInternalApiIsDisabled() throws Exception {
        mvc.perform(get("/api/payment-adapter/internal/v1/payments/550e8400-e29b-41d4-a716-446655440010/query"))
                .andExpect(status().isForbidden());
    }
}
