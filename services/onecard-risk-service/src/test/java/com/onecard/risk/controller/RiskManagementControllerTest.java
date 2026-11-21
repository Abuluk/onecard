package com.onecard.risk.controller;

import com.onecard.common.exception.GlobalExceptionHandler;
import com.onecard.risk.api.dto.RiskRuleVersionVO;
import com.onecard.risk.service.RiskManagementService;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.boot.security.oauth2.client.autoconfigure.servlet.OAuth2ClientWebSecurityAutoConfiguration;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.servlet.OAuth2ResourceServerAutoConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = RiskManagementController.class, excludeAutoConfiguration = {
        OAuth2ClientWebSecurityAutoConfiguration.class, OAuth2ResourceServerAutoConfiguration.class})
@AutoConfigureMockMvc(addFilters = false)
@Import(GlobalExceptionHandler.class)
@ActiveProfiles("test")
class RiskManagementControllerTest {
    @Autowired private MockMvc mvc;
    @MockitoBean private RiskManagementService service;

    @BeforeEach
    void authenticate() {
        Jwt jwt = Jwt.withTokenValue("test").header("alg", "none").subject("operator-1").claim("azp", "admin-client").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void bindsManagementKeyAndAuthenticatedClient() throws Exception {
        var result = new RiskRuleVersionVO(1L, null, new BigDecimal("10.00"), new BigDecimal("100.00"), 10,
                new BigDecimal("10.00"), new BigDecimal("100.00"), 10, "user:operator-1", "test", Instant.EPOCH, true);
        when(service.publish(eq("command-1"), any(), eq("user:operator-1"))).thenReturn(result);
        mvc.perform(post("/api/risk/internal/v2/rules").header("Idempotency-Key", "command-1")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"accountSingle":10.00,"accountDaily":100.00,"accountCount":10,
                                 "cardSingle":10.00,"cardDaily":100.00,"cardCount":10,"changeReason":"test"}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.versionId").value(1))
                .andExpect(jsonPath("$.data.actorId").value("user:operator-1"));
        verify(service).publish(eq("command-1"), any(), eq("user:operator-1"));
    }

    @Test
    void rejectsMissingReasonBeforeCallingService() throws Exception {
        mvc.perform(post("/api/risk/internal/v2/rules/1/rollback").header("Idempotency-Key", "command-2")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        org.mockito.Mockito.verifyNoInteractions(service);
    }

    @Test
    void rejectsMissingIdempotencyKeyAsValidationError() throws Exception {
        mvc.perform(post("/api/risk/internal/v2/rules/1/rollback")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"restore\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        org.mockito.Mockito.verifyNoInteractions(service);
    }

}
