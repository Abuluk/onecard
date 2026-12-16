package com.onecard.clearing;

import com.onecard.clearing.api.dto.ReconciliationImportVO;
import com.onecard.clearing.entity.ReconciliationImport;
import com.onecard.clearing.service.ReconciliationImportService;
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

import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"onecard.clearing.api.enabled=true",
        "onecard.clearing.api.allowed-clients=onecard-payment-adapter-service",
        "onecard.security.issuer-uri=http://issuer.test",
        "springdoc.api-docs.enabled=true",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:1/jwks"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ClearingImportSecurityTest {
    @Autowired private MockMvc mvc;
    @MockitoBean private ReconciliationImportService imports;
    @MockitoBean private JwtDecoder clearingJwtDecoder;

    @Test
    void requiresImportScopeAndApprovedServiceClient() throws Exception {
        when(clearingJwtDecoder.decode("allowed"))
                .thenReturn(token("onecard-payment-adapter-service", "onecard.clearing.reconciliation.import"));
        when(clearingJwtDecoder.decode("wrong-scope"))
                .thenReturn(token("onecard-payment-adapter-service", "other.scope"));
        when(clearingJwtDecoder.decode("wrong-client"))
                .thenReturn(token("other-service", "onecard.clearing.reconciliation.import"));
        when(imports.register(any())).thenReturn(new ReconciliationImport(UUID.randomUUID(), "ALIPAY_DEV", "batch-1",
                "vault://clearing/batch-1", "a".repeat(64), 1,
                ReconciliationImportService.ALIPAY_RECONCILIATION_RULE_VERSION, "REGISTERED", 0, 0,
                Instant.parse("2026-12-12T00:00:00Z"), Instant.parse("2026-12-13T00:00:00Z"), Instant.now()));
        String body = "{\"channelId\":\"ALIPAY_DEV\",\"batchId\":\"batch-1\","
                + "\"objectRef\":\"vault://clearing/batch-1\",\"objectSha256\":\""
                + "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\",\"rowCount\":1,"
                + "\"from\":\"2026-12-12T00:00:00Z\",\"to\":\"2026-12-13T00:00:00Z\"}";
        String path = "/api/clearing/internal/v1/reconciliation/imports";

        for (String bearer : new String[] {"wrong-scope", "wrong-client"}) {
            mvc.perform(post(path).header("Authorization", "Bearer " + bearer)
                            .contentType("application/json").content(body))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(post(path).header("Authorization", "Bearer allowed")
                        .contentType("application/json").content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ruleVersion").value("alipay-reconciliation-v1"));
        mvc.perform(get(path).header("Authorization", "Bearer allowed")).andExpect(status().isForbidden());
    }

    @Test
    void documentsTheSealedRangeOnRegistrationAndRemovesItFromTheProcessingRequest() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.schemas.ReconciliationImportDTO.properties.from.format")
                        .value("date-time"))
                .andExpect(jsonPath("$.components.schemas.ReconciliationImportDTO.properties.to.format")
                        .value("date-time"))
                .andExpect(jsonPath("$.paths['/api/clearing/internal/v1/reconciliation/imports/{importId}/alipay-trade-bill']"
                        + ".post.parameters[*].name").value(org.hamcrest.Matchers.contains("importId")))
                .andExpect(jsonPath("$.paths['/api/clearing/internal/v1/reconciliation/imports'].post.security[0].serviceBearer")
                        .isArray());
    }

    private static Jwt token(String client, String scope) {
        return Jwt.withTokenValue("token").header("alg", "RS256").subject("service")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).claim("azp", client)
                .claim("scope", scope).build();
    }
}
