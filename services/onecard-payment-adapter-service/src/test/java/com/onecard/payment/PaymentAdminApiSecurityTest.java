package com.onecard.payment;

import com.onecard.payment.service.PaymentAdminService;
import com.onecard.payment.service.PaymentChannelConfigurationService;
import com.onecard.payment.vo.AdminPaymentSummaryVO;
import com.onecard.payment.vo.AdminRefundablePaymentPageVO;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "onecard.payment.api.enabled=true",
        "onecard.payment.channel-management.enabled=true",
        "onecard.payment.db.enabled=false",
        "onecard.security.issuer-uri=http://issuer.test",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:1/jwks"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PaymentAdminApiSecurityTest {
    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder paymentAdapterJwtDecoder;

    @MockitoBean
    private PaymentAdminService adminService;

    @MockitoBean
    private PaymentChannelConfigurationService channelService;

    @MockitoBean
    private com.onecard.payment.service.PaymentRefundService refundService;

    @Test
    void paymentSummaryRequiresAdministratorRealmRole() throws Exception {
        when(paymentAdapterJwtDecoder.decode("admin"))
                .thenReturn(token("admin", "onecard-admin"));
        when(paymentAdapterJwtDecoder.decode("user"))
                .thenReturn(token("user", "onecard-user"));
        when(adminService.summary()).thenReturn(new AdminPaymentSummaryVO(2, "15.00", 1));

        mockMvc.perform(get("/api/payments/v1/admin/summary").header("Authorization", "Bearer user"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/payments/v1/admin/summary").header("Authorization", "Bearer admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.todaySucceededPayments").value(2))
                .andExpect(jsonPath("$.data.refundsAwaitingConvergence").value(1));
    }

    @Test
    void refundablePaymentsRequireAdministratorRealmRole() throws Exception {
        when(paymentAdapterJwtDecoder.decode("admin"))
                .thenReturn(token("admin", "onecard-admin"));
        when(paymentAdapterJwtDecoder.decode("user"))
                .thenReturn(token("user", "onecard-user"));
        when(adminService.listRefundablePayments(org.mockito.ArgumentMatchers.any()))
                .thenReturn(new AdminRefundablePaymentPageVO(List.of(), 0, 20, 0));

        mockMvc.perform(get("/api/payments/v1/admin/payments").header("Authorization", "Bearer user"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/payments/v1/admin/payments").header("Authorization", "Bearer admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray());
    }

    @Test
    void paymentChannelsCanBeListedWithoutDatabaseByAdministrator() throws Exception {
        when(paymentAdapterJwtDecoder.decode("admin"))
                .thenReturn(token("admin", "onecard-admin"));
        when(paymentAdapterJwtDecoder.decode("user"))
                .thenReturn(token("user", "onecard-user"));
        when(channelService.list()).thenReturn(List.of());

        mockMvc.perform(get("/api/payments/v1/admin/channels").header("Authorization", "Bearer user"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/payments/v1/admin/channels").header("Authorization", "Bearer admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());
    }

    private static Jwt token(String subject, String role) {
        Instant now = Instant.now();
        return Jwt.withTokenValue(subject).header("alg", "RS256").subject(subject)
                .claim("realm_access", Map.of("roles", List.of(role)))
                .issuedAt(now).expiresAt(now.plusSeconds(60)).build();
    }
}
