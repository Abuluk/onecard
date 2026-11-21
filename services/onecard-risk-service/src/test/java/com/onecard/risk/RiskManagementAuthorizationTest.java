package com.onecard.risk;

import com.onecard.risk.service.RiskManagementService;
import java.time.Instant;
import java.util.Map;
import java.util.List;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"onecard.risk.management.enabled=true",
        "onecard.risk.management.allowed-clients=risk-console"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RiskManagementAuthorizationTest {
    @Autowired private MockMvc mvc;
    @MockitoBean private JwtDecoder decoder;
    @MockitoBean private RiskManagementService management;

    @Test
    void managementRequiresAnAllowedUserSessionScopeAndRoleAndAuditsTheSubject() throws Exception {
        when(decoder.decode("admin")).thenReturn(token("risk-console", "onecard-admin", true, "onecard.risk.rules.manage"));
        when(decoder.decode("service")).thenReturn(token("risk-console", "onecard-admin", false, "onecard.risk.rules.manage"));
        when(decoder.decode("reader")).thenReturn(token("risk-console", "reader", true, "onecard.risk.rules.manage"));
        when(decoder.decode("wrong-client")).thenReturn(token("other", "onecard-admin", true, "onecard.risk.rules.manage"));
        when(decoder.decode("wrong-scope")).thenReturn(token("risk-console", "onecard-admin", true, "onecard.risk.evaluate"));
        String body = """
                {"accountSingle":10,"accountDaily":100,"accountCount":10,
                 "cardSingle":10,"cardDaily":100,"cardCount":10,"changeReason":"test"}
                """;
        for (String bearer : List.of("service", "reader", "wrong-client", "wrong-scope")) {
            mvc.perform(post("/api/risk/internal/v2/rules").header("Authorization", "Bearer " + bearer)
                    .header("Idempotency-Key", "publish-1").contentType("application/json").content(body))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(post("/api/risk/internal/v2/rules").header("Authorization", "Bearer admin")
                .header("Idempotency-Key", "publish-1").contentType("application/json").content(body))
                .andExpect(status().isOk());
        verify(management).publish(eq("publish-1"), any(), eq("user:reviewer-1"));
        mvc.perform(post("/api/risk/internal/v1/rules").header("Authorization", "Bearer admin")
                .contentType("application/json").content(body)).andExpect(status().isForbidden());
    }

    private static Jwt token(String client, String role, boolean user, String scope) {
        var token = Jwt.withTokenValue("test").header("alg", "RS256").subject("reviewer-1")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60))
                .claim("typ", "Bearer").claim("azp", client).claim("scope", scope)
                .claim("realm_access", Map.of("roles", List.of(role)));
        if (user) token.claim("sid", "signed-session");
        return token.build();
    }
}
