package com.onecard.clearing;

import com.onecard.clearing.entity.ReconciliationImport;
import com.onecard.clearing.dto.ReconciliationReportQuery;
import com.onecard.clearing.service.ReconciliationImportService;
import com.onecard.clearing.service.ReconciliationDifferenceQueryService;
import com.onecard.clearing.service.ReconciliationReportService;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.any;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;

@SpringBootTest(properties = {"onecard.clearing.api.enabled=true",
        "onecard.clearing.api.allowed-clients=onecard-payment-adapter-service",
        "onecard.clearing.api.read-clients=clearing-reader",
        "onecard.security.issuer-uri=http://issuer.test",
        "springdoc.api-docs.enabled=true",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:1/jwks"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ClearingImportSecurityTest {
    @Autowired private MockMvc mvc;
    @MockitoBean private ReconciliationImportService imports;
    @MockitoBean private ReconciliationDifferenceQueryService differences;
    @MockitoBean private ReconciliationReportService reports;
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

        String emptyTemplate = "{\"channelId\":\"ALIPAY_DEV\",\"batchId\":\"batch-empty\","
                + "\"objectRef\":\"opaque-clearing-object-1\",\"objectSha256\":\""
                + "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\",\"rowCount\":0,"
                + "\"from\":\"2026-12-12T00:00:00Z\",\"to\":\"2026-12-13T00:00:00Z\"}";
        mvc.perform(post(path).header("Authorization", "Bearer allowed")
                        .contentType("application/json").content(emptyTemplate))
                .andExpect(status().isOk());
        mvc.perform(get(path).header("Authorization", "Bearer allowed")).andExpect(status().isForbidden());
    }

    @Test
    void sourceDifferenceReadRequiresDedicatedScopeAndClient() throws Exception {
        when(clearingJwtDecoder.decode("read-allowed"))
                .thenReturn(token("clearing-reader", "onecard.clearing.reconciliation.read"));
        when(clearingJwtDecoder.decode("read-wrong-scope"))
                .thenReturn(token("clearing-reader", "onecard.clearing.reconciliation.import"));
        when(clearingJwtDecoder.decode("read-wrong-client"))
                .thenReturn(token("other-service", "onecard.clearing.reconciliation.read"));
        UUID importId = UUID.randomUUID();
        when(differences.page(importId, null, null, 20))
                .thenReturn(new ReconciliationDifferenceQueryService.DifferencePage(java.util.List.of(), null, null, false));
        when(reports.page(any())).thenReturn(new ReconciliationReportService.ReportPage(
                java.util.List.of(), null, null, null, false));
        String path = "/api/clearing/internal/v1/reconciliation/imports/" + importId + "/differences";

        for (String bearer : new String[] {"read-wrong-scope", "read-wrong-client"}) {
            mvc.perform(get(path).param("limit", "20").header("Authorization", "Bearer " + bearer))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(get(path).param("limit", "20").header("Authorization", "Bearer read-allowed"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray())
                .andExpect(jsonPath("$.data.hasMore").value(false));
        mvc.perform(get(path).param("limit", "501").header("Authorization", "Bearer read-allowed"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        String reportPath = "/api/clearing/internal/v1/reconciliation/reports/batches";
        mvc.perform(get(reportPath).param("limit", "20")
                        .header("Authorization", "Bearer read-wrong-scope"))
                .andExpect(status().isForbidden());
        mvc.perform(get(reportPath).param("limit", "20")
                        .header("Authorization", "Bearer read-wrong-client"))
                .andExpect(status().isForbidden());
        mvc.perform(get(reportPath).param("limit", "101")
                        .header("Authorization", "Bearer read-allowed"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mvc.perform(get(reportPath).param("limit", "20")
                        .param("registeredFrom", "2026-12-12T00:00:00Z")
                        .param("registeredTo", "2026-12-13T00:00:00Z")
                        .param("channelId", "ALIPAY_DEV")
                        .param("status", "MANUAL_REVIEW")
                        .param("differenceCode", "AMOUNT_MISMATCH")
                        .header("Authorization", "Bearer read-allowed"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray())
                .andExpect(jsonPath("$.data.hasMore").value(false));
        ArgumentCaptor<ReconciliationReportQuery> reportQuery = ArgumentCaptor.forClass(ReconciliationReportQuery.class);
        verify(reports).page(reportQuery.capture());
        assertThat(reportQuery.getValue().registeredFrom()).isEqualTo(Instant.parse("2026-12-12T00:00:00Z"));
        assertThat(reportQuery.getValue().registeredTo()).isEqualTo(Instant.parse("2026-12-13T00:00:00Z"));
        assertThat(reportQuery.getValue().channelId()).isEqualTo("ALIPAY_DEV");
        assertThat(reportQuery.getValue().status()).isEqualTo("MANUAL_REVIEW");
        assertThat(reportQuery.getValue().differenceCode()).isEqualTo("AMOUNT_MISMATCH");
        assertThat(reportQuery.getValue().limit()).isEqualTo(20);
    }

    @Test
    void documentsTheSealedRangeOnRegistrationAndRemovesItFromTheProcessingRequest() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.schemas.ReconciliationImportRequestDTO.properties.from.format")
                        .value("date-time"))
                .andExpect(jsonPath("$.components.schemas.ReconciliationImportRequestDTO.properties.to.format")
                        .value("date-time"))
                .andExpect(jsonPath("$.paths['/api/clearing/internal/v1/reconciliation/imports/{importId}/alipay-trade-bill']"
                        + ".post.parameters[*].name").value(org.hamcrest.Matchers.contains("importId")))
                .andExpect(jsonPath("$.paths['/api/clearing/internal/v1/reconciliation/imports'].post.security[0].serviceBearer")
                        .isArray())
                .andExpect(jsonPath("$.paths['/api/clearing/internal/v1/reconciliation/imports/{importId}/differences']"
                        + ".get.parameters[*].name").value(org.hamcrest.Matchers.containsInAnyOrder(
                                "importId", "afterDifferenceId", "afterRecordType", "limit")))
                .andExpect(jsonPath("$.paths['/api/clearing/internal/v1/reconciliation/imports/{importId}/differences']"
                        + ".get.security[0].serviceBearer").isArray());
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/clearing/internal/v1/reconciliation/reports/batches']"
                        + ".get.parameters[*].name").value(org.hamcrest.Matchers.containsInAnyOrder(
                                "registeredFrom", "registeredTo", "channelId", "status", "differenceCode",
                                "registeredAtCutoff", "afterCreatedAt", "afterImportId", "limit")))
                .andExpect(jsonPath("$.paths['/api/clearing/internal/v1/reconciliation/reports/batches']"
                        + ".get.security[0].serviceBearer").isArray());
    }

    @Test
    void exposesCachedReconciliationMetricsAndRefreshState() throws Exception {
        mvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "onecard_clearing_reconciliation_pending_imports{")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "onecard_clearing_reconciliation_metrics_refresh_enabled{")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "onecard_clearing_reconciliation_pending_imports_refresh_success_timestamp_seconds{")));
    }

    private static Jwt token(String client, String scope) {
        return Jwt.withTokenValue("token").header("alg", "RS256").subject("service")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).claim("azp", client)
                .claim("scope", scope).build();
    }
}
