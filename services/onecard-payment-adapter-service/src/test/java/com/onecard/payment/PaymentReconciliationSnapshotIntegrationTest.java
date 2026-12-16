package com.onecard.payment;

import com.onecard.payment.api.dto.PaymentReconciliationSnapshotQuery;
import com.onecard.payment.service.PaymentIntentService;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "onecard.payment.api.enabled=true",
        "onecard.payment.api.allowed-clients=payment-client",
        "onecard.payment.reconciliation.allowed-clients=clearing-reader",
        "onecard.security.issuer-uri=http://issuer.test",
        "springdoc.api-docs.enabled=true",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:1/jwks"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PaymentReconciliationSnapshotIntegrationTest {
    private static final String CHANNEL = "PHASE10_RECONCILIATION_TEST";
    private static final Instant FROM = Instant.parse("2026-12-12T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-12-13T00:00:00Z");
    private static final Instant SNAPSHOT_AT = TO.minusSeconds(30 * 60);
    private static final UUID ACCOUNT_ID = UUID.fromString("30000000-0000-4000-8000-000000000001");
    private static final UUID FIRST_PAYMENT = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID AFTER_WATERMARK_PAYMENT = UUID.fromString("10000000-0000-4000-8000-000000000002");
    private static final UUID REFUND_PAYMENT = UUID.fromString("10000000-0000-4000-8000-000000000003");
    private static final UUID REFUND_ID = UUID.fromString("20000000-0000-4000-8000-000000000001");

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PaymentIntentService payments;

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private JwtDecoder paymentAdapterJwtDecoder;

    @BeforeEach
    void clearReconciliationPayments() {
        jdbc.update("DELETE FROM payment_refund WHERE payment_id IN (?, ?, ?)",
                FIRST_PAYMENT.toString(), AFTER_WATERMARK_PAYMENT.toString(), REFUND_PAYMENT.toString());
        jdbc.update("DELETE FROM payment_channel_attempt WHERE payment_id IN (?, ?, ?)",
                FIRST_PAYMENT.toString(), AFTER_WATERMARK_PAYMENT.toString(), REFUND_PAYMENT.toString());
        jdbc.update("DELETE FROM payment_intent WHERE channel_id = ?", CHANNEL);
    }

    @Test
    void pagesByPaymentIdentityAndKeepsAttemptAndRefundRowsBehindTheSameWatermark() {
        insertPayment(FIRST_PAYMENT, "payment-operation-1");
        insertPayment(AFTER_WATERMARK_PAYMENT, "payment-operation-2");
        insertPayment(REFUND_PAYMENT, "payment-operation-3");
        insertAttempt(FIRST_PAYMENT, Instant.parse("2026-12-12T08:00:00Z"));
        insertAttempt(AFTER_WATERMARK_PAYMENT, TO.minusSeconds(5 * 60));
        insertAttempt(REFUND_PAYMENT, TO.minusSeconds(5 * 60));
        insertRefund(FIRST_PAYMENT, UUID.randomUUID(), TO.minusSeconds(10 * 60));
        insertRefund(REFUND_PAYMENT, REFUND_ID, TO.minusSeconds(40 * 60));

        var firstPage = payments.reconciliationSnapshots(query(null));
        var secondPage = payments.reconciliationSnapshots(query(firstPage.nextPaymentId()));

        assertThat(firstPage.items()).hasSize(1);
        assertThat(firstPage.items().getFirst().paymentId()).isEqualTo(FIRST_PAYMENT);
        assertThat(firstPage.items().getFirst().operationId()).isEqualTo("payment-operation-1");
        assertThat(firstPage.items().getFirst().accountId()).isEqualTo(ACCOUNT_ID);
        assertThat(firstPage.items().getFirst().currency())
                .isEqualTo(com.onecard.payment.api.dto.PaymentCreditCurrency.CNY);
        assertThat(firstPage.items().getFirst().refunds()).isEmpty();
        assertThat(firstPage.nextPaymentId()).isEqualTo(FIRST_PAYMENT);
        assertThat(firstPage.hasMore()).isTrue();
        assertThat(firstPage.snapshotAt()).isEqualTo(SNAPSHOT_AT);
        assertThat(firstPage.completeThrough()).isEqualTo(SNAPSHOT_AT);
        assertThat(firstPage.complete()).isFalse();

        assertThat(secondPage.items()).hasSize(1);
        assertThat(secondPage.items().getFirst().paymentId()).isEqualTo(REFUND_PAYMENT);
        assertThat(secondPage.items().getFirst().paymentCompletedAt()).isNull();
        assertThat(secondPage.items().getFirst().refunds()).singleElement().satisfies(refund -> {
            assertThat(refund.refundId()).isEqualTo(REFUND_ID);
            assertThat(refund.accountReversalOperationId()).isEqualTo("payment-refund-" + REFUND_ID);
        });
        assertThat(secondPage.hasMore()).isFalse();
        assertThat(secondPage.snapshotAt()).isEqualTo(firstPage.snapshotAt());
        assertThat(secondPage.complete()).isFalse();
    }

    @Test
    void protectsThePagedSnapshotAndPublishesItsRuntimeContract() throws Exception {
        Instant from = TO.minusSeconds(3600);
        when(paymentAdapterJwtDecoder.decode("allowed"))
                .thenReturn(token("clearing-reader", "onecard.payment.reconciliation.read"));
        when(paymentAdapterJwtDecoder.decode("wrong-scope"))
                .thenReturn(token("clearing-reader", "onecard.payment.intent.manage"));
        when(paymentAdapterJwtDecoder.decode("wrong-client"))
                .thenReturn(token("payment-client", "onecard.payment.reconciliation.read"));

        for (String bearer : new String[] {"wrong-scope", "wrong-client"}) {
            mvc.perform(get("/api/payment-adapter/internal/v1/reconciliation/snapshots")
                            .header("Authorization", "Bearer " + bearer)
                            .param("channelId", CHANNEL).param("from", from.toString())
                            .param("to", TO.toString()).param("limit", "100"))
                    .andExpect(status().isForbidden());
        }

        mvc.perform(get("/api/payment-adapter/internal/v1/reconciliation/snapshots")
                        .header("Authorization", "Bearer allowed")
                        .param("channelId", CHANNEL).param("from", from.toString())
                        .param("to", TO.toString()).param("limit", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray())
                .andExpect(jsonPath("$.data.complete").value(true))
                .andExpect(jsonPath("$.data.snapshotAt").exists());

        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("snapshotAt")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("completeThrough")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("onecard.payment.reconciliation.read")))
                .andExpect(jsonPath("$.components.schemas.ReconciliationImportDTO.properties.from.format")
                        .value("date-time"))
                .andExpect(jsonPath("$.components.schemas.ReconciliationImportDTO.properties.to.format")
                        .value("date-time"))
                .andExpect(jsonPath("$.components.schemas.PaymentReconciliationSnapshotVO.properties.accountId.format")
                        .value("uuid"))
                .andExpect(jsonPath("$.components.schemas.PaymentReconciliationSnapshotVO.properties.currency.enum[0]")
                        .value("CNY"))
                .andExpect(jsonPath("$.paths['/api/payment-adapter/internal/v1/reconciliation/imports']"
                        + ".post.security[0].serviceBearer").isArray());
    }

    private static PaymentReconciliationSnapshotQuery query(UUID afterPaymentId) {
        return new PaymentReconciliationSnapshotQuery(CHANNEL, FROM, TO, afterPaymentId, 1, SNAPSHOT_AT);
    }

    private void insertPayment(UUID paymentId, String operationId) {
        jdbc.update("INSERT INTO payment_intent (payment_id, operation_id, account_id, amount, currency, channel_id, "
                        + "merchant_order_no, platform_status, channel_status, account_status, refund_status, "
                        + "clearing_status, request_digest, expires_at, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, 'CNY', ?, ?, 'SUCCEEDED', 'SUCCEEDED', 'POSTED', 'NOT_REQUESTED', "
                        + "'UNMATCHED', ?, ?, ?, ?)",
                paymentId.toString(), operationId, ACCOUNT_ID.toString(), new BigDecimal("0.01"), CHANNEL,
                "merchant-" + operationId, "a".repeat(64), Timestamp.from(TO), Timestamp.from(FROM), Timestamp.from(FROM));
    }

    private void insertAttempt(UUID paymentId, Instant responseAt) {
        Instant requestedAt = responseAt.minusSeconds(1);
        jdbc.update("INSERT INTO payment_channel_attempt (attempt_id, payment_id, request_type, request_no, "
                        + "request_time, response_time, status) VALUES (?, ?, 'PAYMENT_CREATE', ?, ?, ?, 'SUCCEEDED')",
                UUID.randomUUID().toString(), paymentId.toString(), paymentId.toString(),
                Timestamp.from(requestedAt), Timestamp.from(responseAt));
    }

    private void insertRefund(UUID paymentId, UUID refundId, Instant updatedAt) {
        jdbc.update("INSERT INTO payment_refund (refund_id, payment_id, refund_request_no, amount, currency, "
                        + "refund_status, account_status, reason, create_time, update_time) "
                        + "VALUES (?, ?, ?, 0.01, 'CNY', 'REVERSED', 'POSTED', 'test', ?, ?)",
                refundId.toString(), paymentId.toString(), "refund-" + refundId,
                Timestamp.from(updatedAt.minusSeconds(60)), Timestamp.from(updatedAt));
    }

    private static Jwt token(String client, String scope) {
        Instant now = Instant.now();
        return Jwt.withTokenValue("token").header("alg", "RS256").subject("clearing-service")
                .issuer("http://issuer.test").audience(java.util.List.of("onecard-payment-adapter-service"))
                .issuedAt(now).expiresAt(now.plusSeconds(60)).claim("azp", client).claim("scope", scope).build();
    }
}
