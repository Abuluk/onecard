package com.onecard.transaction;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.ReservationStatus;
import com.onecard.account.api.dto.ReservationVO;
import com.onecard.common.result.Result;
import com.onecard.common.security.SignedEvent;
import com.onecard.risk.api.dto.RiskDecision;
import com.onecard.risk.api.dto.RiskDecisionVO;
import com.onecard.transaction.dto.OfflineAcceptedDTO;
import com.onecard.transaction.service.OfflineReviewService;
import com.onecard.transaction.service.AccountReviewEventHandler;
import com.onecard.transaction.service.TransactionRiskGate;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.common.message.Message;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "ONECARD_REVIEW_MQ_IT_ENABLED", matches = "true")
class AccountReviewRocketMqIntegrationTest {
    @Autowired private OfflineReviewService review;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;
    @MockitoBean private AccountServiceClient account;
    @MockitoBean private TransactionRiskGate risk;
    @MockitoSpyBean private AccountReviewEventHandler handler;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("service.auth-test-target-url", () -> "127.0.0.1:1");
        String databaseUrl = System.getenv("ONECARD_REVIEW_TRANSACTION_DB_URL");
        if (databaseUrl != null && !databaseUrl.isBlank()) {
            registry.add("spring.datasource.url", () -> required("ONECARD_REVIEW_TRANSACTION_DB_URL"));
            registry.add("spring.datasource.username", () -> required("ONECARD_REVIEW_DB_USER"));
            registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("ONECARD_REVIEW_DB_PASSWORD", ""));
        }
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("onecard.transaction.review-consumer.enabled", () -> true);
        registry.add("onecard.transaction.review-consumer.namesrv-addr", () -> required("ONECARD_REVIEW_MQ_NAMESRV"));
        registry.add("onecard.transaction.review-consumer.topic", () -> required("ONECARD_REVIEW_MQ_TOPIC"));
        registry.add("onecard.transaction.review-consumer.consumer-group", () -> "review-it-" + UUID.randomUUID());
        registry.add("onecard.transaction.review-consumer.verification-public-key", () -> required("ONECARD_REVIEW_MQ_PUBLIC_KEY"));
    }

    @Test
    void consumesTheActualAccountOutboxReviewEvent() throws Exception {
        var fixture = json.readTree(Files.readString(Path.of(required("ONECARD_REVIEW_MQ_FIXTURE"))));
        String eventId = fixture.get("eventId").asString();
        var request = new OfflineAcceptedDTO(fixture.get("offlineOperation").asString(), "test",
                fixture.get("terminalId").asString(), 1, UUID.fromString(fixture.get("reservationId").asString()),
                UUID.fromString(fixture.get("accountId").asString()), UUID.fromString(fixture.get("cardId").asString()),
                "2.00", CurrencyCode.CNY, 1, Instant.parse("2026-11-19T02:00:00Z"));
        var reservation = new ReservationVO(request.reservationId(), request.accountId(), request.cardId(), request.terminalId(),
                "5.00", "5.00", CurrencyCode.CNY, 1, Instant.parse("2026-11-20T02:00:00Z"), ReservationStatus.NEED_REVIEW);
        when(account.getReservation(request.reservationId())).thenReturn(Result.success(reservation));
        when(account.settleReservation(eq(request.reservationId()), any())).thenReturn(Result.success(reservation));
        when(risk.evaluate(any())).thenReturn(Result.success(new RiskDecisionVO(request.operationId(),
                RiskDecision.NEED_REVIEW, "DEVICE_EVIDENCE_UNVERIFIED", 1, request.occurredAt(), false)));
        var delivered = new CountDownLatch(1);
        org.mockito.Mockito.doAnswer(invocation -> {
            Object result = invocation.callRealMethod();
            byte[] body = invocation.getArgument(0);
            if (eventId.equals(json.readTree(body).get("eventId").asString())) delivered.countDown();
            return result;
        }).when(handler).handle(any());
        review.register(request);
        review.advance(request.operationId());
        review.advance(request.operationId());
        assertThat(delivered.await(90, TimeUnit.SECONDS)).isTrue();
        boolean compensated = "COMPENSATED".equals(fixture.get("state").asString());
        String table = compensated ? "offline_compensation_result" : "offline_review_result";
        assertThat(jdbc.queryForObject("SELECT journal_id FROM " + table + " WHERE event_id = ?",
                String.class, eventId)).isEqualTo(fixture.get("journalId").asString());
        assertThat(jdbc.queryForObject("SELECT state FROM offline_transaction WHERE operation_id = ?",
                String.class, request.operationId())).isEqualTo(fixture.get("state").asString());
        if (compensated) {
            assertThat(jdbc.queryForObject("SELECT decision FROM offline_review_result WHERE offline_operation_id = ?",
                    String.class, request.operationId())).isEqualTo("COMPENSATING");
        }
    }

    @Test
    void retryAndDuplicateAccountEventsProduceOneDurableReviewResult() throws Exception {
        String suffix = UUID.randomUUID().toString();
        var request = new OfflineAcceptedDTO("offline-" + suffix, "test", "terminal-" + suffix, 1,
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "2.00", CurrencyCode.CNY, 1,
                Instant.parse("2026-11-19T02:00:00Z"));
        var reservation = new ReservationVO(request.reservationId(), request.accountId(), request.cardId(), request.terminalId(),
                "5.00", "5.00", CurrencyCode.CNY, 1, Instant.parse("2026-11-20T02:00:00Z"), ReservationStatus.NEED_REVIEW);
        when(account.getReservation(request.reservationId())).thenReturn(Result.success(reservation));
        when(account.settleReservation(eq(request.reservationId()), any())).thenReturn(Result.success(reservation));
        when(risk.evaluate(any())).thenReturn(Result.success(new RiskDecisionVO(request.operationId(),
                RiskDecision.NEED_REVIEW, "DEVICE_EVIDENCE_UNVERIFIED", 1, request.occurredAt(), false)));
        review.register(request);
        review.advance(request.operationId());
        review.advance(request.operationId());
        String eventId = UUID.randomUUID().toString();
        String payload = json.writeValueAsString(new Payload(request.operationId(), request.reservationId(),
                new BigDecimal("2.00"), "APPROVED", UUID.randomUUID()));
        String body = json.writeValueAsString(new Envelope(eventId, "review-" + suffix, "RESERVATION_REVIEW_APPROVED",
                1, "RESERVATION", request.reservationId().toString(), payload, Instant.now()));
        var delivered = new CountDownLatch(2);
        var failOnce = new AtomicBoolean(true);
        org.mockito.Mockito.doAnswer(invocation -> {
            if (failOnce.compareAndSet(true, false)) {
                throw new IllegalStateException("Simulated transient processing failure");
            }
            Object result = invocation.callRealMethod();
            delivered.countDown();
            return result;
        }).when(handler).handle(any());
        var producer = new DefaultMQProducer("review-it-producer-" + suffix);
        producer.setNamesrvAddr(required("ONECARD_REVIEW_MQ_NAMESRV"));
        try {
            producer.start();
            Message message = new Message(required("ONECARD_REVIEW_MQ_TOPIC"), "RESERVATION_REVIEW_APPROVED", eventId,
                    body.getBytes(StandardCharsets.UTF_8));
            message.putUserProperty(SignedEvent.SIGNATURE_PROPERTY, SignedEvent.sign(required("ONECARD_REVIEW_MQ_PRIVATE_KEY"),
                    message.getTopic(), message.getTags(), message.getKeys(), message.getBody()));
            producer.send(message);
            producer.send(message);
            assertThat(delivered.await(90, TimeUnit.SECONDS)).isTrue();
            assertThat(failOnce).isFalse();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM offline_review_result WHERE event_id = ?",
                    Integer.class, eventId)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT state FROM offline_transaction WHERE operation_id = ?",
                    String.class, request.operationId())).isEqualTo("POSTED");
        } finally {
            producer.shutdown();
        }
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing integration setting: " + name);
        return value;
    }

    private record Payload(String holdOperationId, UUID reservationId, BigDecimal amount, String decision, UUID journalId) { }
    private record Envelope(String eventId, String operationId, String eventType, int schemaVersion,
            String aggregateType, String aggregateId, String payload, Instant occurredAt) { }
}
