package com.onecard.risk;

import com.onecard.risk.api.dto.RiskDecision;
import com.onecard.risk.api.dto.RiskDecisionVO;
import com.onecard.risk.service.RiskDecisionService;
import java.time.Instant;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "onecard.risk.api.enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RiskEnabledApiTest {
    @Autowired private MockMvc mvc;
    @MockitoBean private JwtDecoder jwtDecoder;
    @MockitoBean private RiskDecisionService risk;

    @Test
    void enablingEvaluationStillChecksScopeAndClientAndKeepsManagementClosed() throws Exception {
        when(jwtDecoder.decode("allowed")).thenReturn(token("test-client", "onecard.risk.evaluate"));
        when(jwtDecoder.decode("wrong-scope")).thenReturn(token("test-client", "onecard.risk.outcome"));
        when(jwtDecoder.decode("wrong-client")).thenReturn(token("other", "onecard.risk.evaluate"));
        when(risk.evaluate(any())).thenReturn(new RiskDecisionVO("op-1", RiskDecision.UNAVAILABLE,
                "ACCOUNT_UNAVAILABLE", 1, Instant.parse("2026-11-19T02:00:00Z"), false));
        String body = "{\"operationId\":\"op-1\",\"accountId\":\"550e8400-e29b-41d4-a716-446655440000\","
                + "\"cardId\":\"550e8400-e29b-41d4-a716-446655440001\",\"amount\":\"1.00\",\"mode\":\"ONLINE\",\"occurredAt\":\"2026-11-19T02:00:00Z\"}";
        for (String bearer : new String[] {"wrong-scope", "wrong-client"}) {
            mvc.perform(post("/api/risk/internal/v1/decisions").header("Authorization", "Bearer " + bearer)
                    .contentType("application/json").content(body)).andExpect(status().isForbidden());
        }
        mvc.perform(post("/api/risk/internal/v1/decisions").header("Authorization", "Bearer allowed")
                .contentType("application/json").content(body)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.decision").value("UNAVAILABLE"));
        mvc.perform(post("/api/risk/internal/v2/rules").header("Authorization", "Bearer allowed")
                .contentType("application/json").content("{}")).andExpect(status().isForbidden());
    }

    private static Jwt token(String client, String scope) {
        return Jwt.withTokenValue("token").header("alg", "RS256").subject("service")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).claim("azp", client).claim("scope", scope).build();
    }
}
