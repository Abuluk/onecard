package com.onecard.transaction;

import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.device.api.DeviceConsumptionDigest;
import com.onecard.transaction.entity.TransactionCredit;
import com.onecard.transaction.entity.TransactionDebit;
import com.onecard.transaction.api.dto.TransactionReconciliationSnapshotPageVO;
import com.onecard.transaction.api.dto.TransactionReconciliationSnapshotVO;
import com.onecard.transaction.api.dto.TransactionReconciliationType;
import com.onecard.transaction.api.dto.TransactionCurrencyCode;
import java.util.List;
import com.onecard.transaction.service.DeviceConsumptionEventHandler;
import com.onecard.transaction.service.DeviceConsumptionDlqReplayService;
import com.onecard.transaction.service.TransactionCreditService;
import com.onecard.transaction.service.TransactionDebitService;
import com.onecard.transaction.service.TransactionAdminService;
import com.onecard.transaction.service.VoucherManagementService;
import com.onecard.transaction.vo.TransactionAdminSummaryVO;
import com.onecard.transaction.vo.VoucherCampaignPageVO;
import com.onecard.transaction.service.VoucherWalletService;
import com.onecard.transaction.vo.VoucherRedemptionPageVO;
import com.onecard.transaction.vo.DeviceConsumptionDlqReplayVO;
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
import tools.jackson.databind.json.JsonMapper;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.hamcrest.Matchers.containsString;

@SpringBootTest(properties = {"onecard.transaction.api.enabled=true", "onecard.transaction.api.allowed-clients=terminal-service",
        "onecard.transaction.credit.allowed-clients=payment-adapter",
        "onecard.transaction.reconciliation.allowed-clients=clearing-service",
        "onecard.transaction.reconciliation.allowed-clients=clearing-service",
        "onecard.transaction.device-consumer.dlq-replay.enabled=true",
        "onecard.transaction.device-consumer.dlq-replay.allowed-clients=dlq-operator",
        "onecard.security.issuer-uri=http://issuer.test", "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:1/jwks",
        "service.auth-test-target-url=127.0.0.1:1", "springdoc.api-docs.enabled=true"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TransactionDebitApiTest {
    @Autowired private MockMvc mvc;
    @MockitoBean private TransactionDebitService service;
    @MockitoBean private TransactionAdminService adminService;
    @MockitoBean private VoucherManagementService vouchers;
    @MockitoBean private VoucherWalletService voucherWallet;
    @MockitoBean private TransactionCreditService creditService;
    @MockitoBean private com.onecard.transaction.service.TransactionReconciliationService reconciliationService;
    @MockitoBean private DeviceConsumptionDlqReplayService dlqReplayService;
    @MockitoBean private DeviceConsumptionEventHandler deviceConsumptions;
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

    @Test
    void confirmedCreditRequiresDedicatedClientAndScope() throws Exception {
        when(transactionJwtDecoder.decode("allowed-credit"))
                .thenReturn(token("payment-adapter", "onecard.transaction.credit"));
        when(transactionJwtDecoder.decode("debit-scope"))
                .thenReturn(token("payment-adapter", "onecard.transaction.debit"));
        when(transactionJwtDecoder.decode("wrong-credit-client"))
                .thenReturn(token("terminal-service", "onecard.transaction.credit"));
        when(transactionJwtDecoder.decode("reconciliation-allowed"))
                .thenReturn(token("clearing-service", "onecard.transaction.reconciliation.read"));
        when(transactionJwtDecoder.decode("reconciliation-wrong-scope"))
                .thenReturn(token("clearing-service", "onecard.transaction.debit"));
        when(transactionJwtDecoder.decode("reconciliation-wrong-client"))
                .thenReturn(token("payment-adapter", "onecard.transaction.reconciliation.read"));
        var credit = new TransactionCredit("credit-1", UUID.randomUUID(), new BigDecimal("5.00"), CurrencyCode.CNY,
                "AGGREGATOR", "payment-1", TransactionCredit.State.CREDIT_PENDING, null, null);
        when(creditService.submit(any())).thenReturn(credit);
        String path = "/api/transactions/internal/v1/credits";
        String body = "{\"operationId\":\"credit-1\",\"accountId\":\"" + credit.accountId()
                + "\",\"amount\":\"5.00\",\"currency\":\"CNY\",\"sourceType\":\"AGGREGATOR\",\"sourceRef\":\"payment-1\"}";

        for (String bearer : new String[] {"debit-scope", "wrong-credit-client"}) {
            mvc.perform(post(path).header("Authorization", "Bearer " + bearer).contentType("application/json").content(body))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(post(path).header("Authorization", "Bearer allowed-credit").contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.state").value("CREDIT_PENDING"));

        UUID journalId = UUID.randomUUID();
        when(creditService.recordOutcome(eq("credit-1"), any())).thenReturn(new TransactionCredit("credit-1",
                credit.accountId(), credit.amount(), credit.currency(), credit.sourceType(), credit.sourceRef(),
                TransactionCredit.State.COMPLETED, journalId, null));
        String outcomePath = "/api/transactions/internal/v1/credits/credit-1/outcome";
        String outcomeBody = "{\"accountId\":\"" + credit.accountId()
                + "\",\"currency\":\"CNY\",\"outcome\":\"POSTED\",\"journalId\":\""
                + journalId + "\"}";
        for (String bearer : new String[] {"debit-scope", "wrong-credit-client"}) {
            mvc.perform(post(outcomePath).header("Authorization", "Bearer " + bearer)
                    .contentType("application/json").content(outcomeBody)).andExpect(status().isForbidden());
        }
        mvc.perform(post(outcomePath).header("Authorization", "Bearer allowed-credit")
                .contentType("application/json").content(outcomeBody)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.state").value("COMPLETED"));
    }

    @Test
    void reconciliationSnapshotsRequireDedicatedScopeAndApprovedClient() throws Exception {
        when(transactionJwtDecoder.decode("reconciliation-allowed"))
                .thenReturn(token("clearing-service", "onecard.transaction.reconciliation.read"));
        when(transactionJwtDecoder.decode("reconciliation-wrong-scope"))
                .thenReturn(token("clearing-service", "onecard.transaction.debit"));
        when(transactionJwtDecoder.decode("reconciliation-wrong-client"))
                .thenReturn(token("payment-adapter", "onecard.transaction.reconciliation.read"));
        UUID accountId = UUID.randomUUID();
        UUID journalId = UUID.randomUUID();
        var item = new TransactionReconciliationSnapshotVO(TransactionReconciliationType.DEBIT,
                "reconciliation-operation", accountId, UUID.randomUUID(), new BigDecimal("1.00"),
                TransactionCurrencyCode.CNY, "SALE", "source-1", "COMPLETED", journalId,
                Instant.parse("2026-12-16T10:00:00Z"), Instant.parse("2026-12-16T10:01:00Z"),
                null, null, null, null, null, null);
        when(reconciliationService.findSnapshots(any())).thenReturn(
                new TransactionReconciliationSnapshotPageVO(List.of(item), null, null, null, false,
                        Instant.now(), Instant.now(), true));

        String path = "/api/transactions/internal/v1/reconciliation/snapshots";
        for (String bearer : new String[] {"reconciliation-wrong-scope", "reconciliation-wrong-client"}) {
            mvc.perform(get(path).param("from", "2026-12-16T00:00:00Z").param("to", "2026-12-17T00:00:00Z")
                            .param("limit", "100").header("Authorization", "Bearer " + bearer))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(get(path).param("from", "2026-12-16T00:00:00Z").param("to", "2026-12-17T00:00:00Z")
                        .param("limit", "100").header("Authorization", "Bearer reconciliation-allowed"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].operationId").value("reconciliation-operation"))
                .andExpect(jsonPath("$.data.items[0].journalId").value(journalId.toString()));
        mvc.perform(get(path).param("from", "2026-12-16T00:00:00Z").param("to", "2026-12-17T00:00:00Z")
                        .param("limit", "501").header("Authorization", "Bearer reconciliation-allowed"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void runtimeApiDocsDescribeTransactionReconciliationQueryAndAuthentication() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/api/transactions/internal/v1/reconciliation/snapshots")))
                .andExpect(content().string(containsString("afterOperationId")))
                .andExpect(content().string(containsString("reservationReleaseOperationId")))
                .andExpect(content().string(containsString("serviceBearer")))
                .andExpect(content().string(containsString("onecard.transaction.reconciliation.read")))
                .andExpect(jsonPath("$.paths['/api/transactions/v1/admin/vouchers/campaigns'].get.parameters[*].name")
                        .value(org.hamcrest.Matchers.containsInAnyOrder("page", "size", "search", "status")))
                .andExpect(jsonPath("$.paths['/api/transactions/v1/admin/vouchers/campaigns'].get.security[0].bearerAuth")
                        .isArray())
                .andExpect(jsonPath("$.paths['/api/transactions/v1/admin/vouchers/campaigns'].post.requestBody")
                        .exists())
                .andExpect(jsonPath("$.paths['/api/transactions/v1/admin/vouchers/approvals/{approvalId}/decisions'].post")
                        .exists())
                .andExpect(jsonPath("$.paths['/api/transactions/v1/me/vouchers/campaigns'].get.security[0].bearerAuth")
                        .isArray())
                .andExpect(jsonPath("$.paths['/api/transactions/v1/me/vouchers/campaigns/{campaignId}/claims'].post.requestBody")
                        .exists())
                .andExpect(jsonPath("$.paths['/api/transactions/v1/me/vouchers/redemptions'].get.security[0].bearerAuth")
                        .isArray())
                .andExpect(jsonPath("$.paths['/api/transactions/internal/v1/reconciliation/voucher-redemptions'].get.security[0].serviceBearer")
                        .isArray());
    }

    @Test
    void synchronousDeviceDebitUsesTheDebitScopeAndReturnsItsPersistedState() throws Exception {
        when(transactionJwtDecoder.decode("allowed"))
                .thenReturn(token("terminal-service", "onecard.transaction.debit"));
        when(transactionJwtDecoder.decode("wrong-client"))
                .thenReturn(token("other", "onecard.transaction.debit"));
        when(transactionJwtDecoder.decode("wrong-scope"))
                .thenReturn(token("terminal-service", "other"));
        UUID messageId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        UUID cardId = UUID.randomUUID();
        String tenantId = "school-a";
        String terminalId = "terminal-a";
        String operationId = tenantId + ":" + terminalId + ":" + messageId;
        var debit = new TransactionDebit(operationId, accountId, cardId, new BigDecimal("1.00"), CurrencyCode.CNY,
                "DEVICE_CONSUMPTION", "receipt-1", Instant.now(), TransactionDebit.State.RISK_PENDING, null, null,
                TransactionDebit.AccountProtocol.COMMAND, null);
        when(deviceConsumptions.submitOnline(any())).thenReturn(debit);
        String payload = "{\"accountId\":\"" + accountId + "\",\"cardId\":\"" + cardId
                + "\",\"amount\":\"1.00\",\"currency\":\"CNY\",\"sourceRef\":\"receipt-1\"}";
        JsonMapper json = JsonMapper.builder().build();
        String body = "{\"tenantId\":\"" + tenantId + "\",\"terminalId\":\"" + terminalId
                + "\",\"messageId\":\"" + messageId + "\",\"schemaVersion\":1,\"localSeqNo\":1,"
                + "\"payloadDigest\":\"" + DeviceConsumptionDigest.calculate(json.readTree(payload), json)
                + "\",\"issuedAt\":\"2026-12-08T00:00:00Z\",\"occurredAt\":\"2026-12-08T00:00:00Z\","
                + "\"payload\":" + payload + "}";
        String path = "/api/transactions/internal/v1/device-consumptions";

        mvc.perform(post(path).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        mvc.perform(post(path).header("Authorization", "Bearer wrong-client").contentType("application/json")
                        .content(body)).andExpect(status().isForbidden());
        mvc.perform(post(path).header("Authorization", "Bearer wrong-scope").contentType("application/json")
                        .content(body)).andExpect(status().isForbidden());
        mvc.perform(post(path).header("Authorization", "Bearer allowed").contentType("application/json")
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.operationId").value(operationId))
                .andExpect(jsonPath("$.data.state").value("RISK_PENDING"));
    }

    @Test
    void dlqReplayRequiresItsOwnOperatorScopeAndAllowlist() throws Exception {
        UUID messageId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        when(transactionJwtDecoder.decode("dlq-allowed"))
                .thenReturn(token("dlq-operator", "onecard.transaction.device-consumption.dlq.replay"));
        when(transactionJwtDecoder.decode("wrong-dlq-client"))
                .thenReturn(token("terminal-service", "onecard.transaction.device-consumption.dlq.replay"));
        when(transactionJwtDecoder.decode("wrong-dlq-scope"))
                .thenReturn(token("dlq-operator", "onecard.transaction.debit"));
        when(dlqReplayService.replay(messageId, "dlq-replay-key-1", "dlq-operator"))
                .thenReturn(new DeviceConsumptionDlqReplayVO(messageId, "REPLAYED", 1, Instant.now(), null));
        String path = "/api/transactions/internal/v1/device-consumption-dlq/" + messageId + "/replays";

        mvc.perform(post(path).header("Idempotency-Key", "dlq-replay-key-1"))
                .andExpect(status().isUnauthorized());
        for (String bearer : new String[] {"wrong-dlq-client", "wrong-dlq-scope"}) {
            mvc.perform(post(path).header("Authorization", "Bearer " + bearer)
                            .header("Idempotency-Key", "dlq-replay-key-1"))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(post(path).header("Authorization", "Bearer dlq-allowed")
                        .header("Idempotency-Key", "dlq-replay-key-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.messageId").value(messageId.toString()))
                .andExpect(jsonPath("$.data.replayStatus").value("REPLAYED"));
    }

    @Test
    void transactionSummaryRequiresAdministratorRealmRole() throws Exception {
        when(transactionJwtDecoder.decode("user-token")).thenReturn(portalToken("onecard-user"));
        when(transactionJwtDecoder.decode("admin-token")).thenReturn(portalToken("onecard-admin"));
        when(adminService.summary()).thenReturn(new TransactionAdminSummaryVO(3, "21.50"));

        mvc.perform(get("/api/transactions/v1/admin/summary").header("Authorization", "Bearer user-token"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/transactions/v1/admin/summary").header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.todayCompletedCount").value(3));
    }

    @Test
    void voucherCampaignManagementRequiresAdministratorRole() throws Exception {
        when(transactionJwtDecoder.decode("user-token")).thenReturn(portalToken("onecard-user"));
        when(transactionJwtDecoder.decode("admin-token")).thenReturn(portalToken("onecard-admin"));
        when(vouchers.campaigns(0, 20, null, null)).thenReturn(new VoucherCampaignPageVO(List.of(), 0, 20, 0));
        String path = "/api/transactions/v1/admin/vouchers/campaigns";

        mvc.perform(get(path).param("size", "20").header("Authorization", "Bearer user-token"))
                .andExpect(status().isForbidden());
        mvc.perform(get(path).param("size", "20").header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @Test
    void personalVoucherRedemptionsAreDocumentedAndRequireUserRole() throws Exception {
        when(transactionJwtDecoder.decode("user-token")).thenReturn(portalToken(UUID.randomUUID().toString(), "onecard-user"));
        when(transactionJwtDecoder.decode("admin-token")).thenReturn(portalToken("onecard-admin"));
        when(voucherWallet.redemptions(any(UUID.class), eq(0), eq(20)))
                .thenReturn(new VoucherRedemptionPageVO(List.of(), 0, 20, 0));
        String path = "/api/transactions/v1/me/vouchers/redemptions";

        mvc.perform(get(path).header("Authorization", "Bearer admin-token"))
                .andExpect(status().isForbidden());
        mvc.perform(get(path).header("Authorization", "Bearer user-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/transactions/v1/me/vouchers/redemptions'].get.parameters[*].name")
                        .value(org.hamcrest.Matchers.containsInAnyOrder("page", "size")))
                .andExpect(jsonPath("$.paths['/api/transactions/v1/me/vouchers/redemptions'].get.security[0].bearerAuth")
                        .isArray());
    }

    private static Jwt token(String client, String scope) {
        return Jwt.withTokenValue("token").header("alg", "RS256").subject("service")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).claim("azp", client).claim("scope", scope).build();
    }

    private static Jwt portalToken(String role) {
        return portalToken("local-test-user", role);
    }

    private static Jwt portalToken(String subject, String role) {
        Instant now = Instant.now();
        return Jwt.withTokenValue("portal-token").header("alg", "RS256").subject(subject)
                .claim("realm_access", java.util.Map.of("roles", java.util.List.of(role)))
                .issuedAt(now).expiresAt(now.plusSeconds(60)).build();
    }
}
