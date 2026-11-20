package com.onecard.transaction;

import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.transaction.entity.TransactionDebit;
import com.onecard.transaction.service.TransactionDebitService;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"onecard.transaction.api.enabled=true", "onecard.transaction.api.allowed-clients=terminal-service",
        "onecard.security.issuer-uri=http://issuer.test", "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:1/jwks",
        "service.auth-test-target-url=127.0.0.1:1"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TransactionDebitApiTest {
    @Autowired private MockMvc mvc;
    @MockitoBean private TransactionDebitService service;
    @MockitoBean private JwtDecoder transactionJwtDecoder;

    @Test
    void authenticatesClientValidatesInputAndPreservesPendingState() throws Exception {
        when(transactionJwtDecoder.decode("allowed")).thenReturn(token("terminal-service", "onecard.transaction.debit"));
        when(transactionJwtDecoder.decode("wrong-client")).thenReturn(token("other", "onecard.transaction.debit"));
        when(transactionJwtDecoder.decode("wrong-scope")).thenReturn(token("terminal-service", "other"));
        String path = "/api/transactions/internal/v1/debits";
        mvc.perform(post(path).contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
        for (String bearer : new String[] {"wrong-client", "wrong-scope"}) {
            mvc.perform(post(path).header("Authorization", "Bearer " + bearer).contentType("application/json").content("{}"))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(post(path).header("Authorization", "Bearer allowed").contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest());
        var pending = new TransactionDebit("op-1", UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("1.00"),
                CurrencyCode.CNY, "SALE", "source-1", Instant.now(), TransactionDebit.State.RISK_PENDING, null, null,
                TransactionDebit.AccountProtocol.COMMAND, null);
        when(service.submit(any())).thenReturn(pending);
        String body = "{\"operationId\":\"op-1\",\"accountId\":\"" + pending.accountId() + "\",\"cardId\":\""
                + pending.cardId() + "\",\"amount\":\"1.00\",\"currency\":\"CNY\",\"sourceType\":\"SALE\",\"sourceRef\":\"source-1\"}";
        mvc.perform(post(path).header("Authorization", "Bearer allowed").contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.state").value("RISK_PENDING"));
    }

    private static Jwt token(String client, String scope) {
        return Jwt.withTokenValue("token").header("alg", "RS256").subject("service")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).claim("azp", client).claim("scope", scope).build();
    }
}
