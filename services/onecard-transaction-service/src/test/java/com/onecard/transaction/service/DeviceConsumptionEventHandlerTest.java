package com.onecard.transaction.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.DebitCommandStatus;
import com.onecard.account.api.dto.DebitCommandVO;
import com.onecard.account.api.dto.DebitFundsDTO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.risk.api.dto.RiskDecision;
import com.onecard.risk.api.dto.RiskDecisionVO;
import com.onecard.transaction.mapper.DeviceConsumptionInboxMapper;
import com.onecard.transaction.mapper.TransactionDebitMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceConsumptionEventHandlerTest {

    @Mock
    private DeviceConsumptionInboxMapper inboxMapper;

    @Mock
    private TransactionDebitService transactionService;

    private DeviceConsumptionEventHandler handler;

    @BeforeEach
    void setUp() {
        handler = new DeviceConsumptionEventHandler(JsonMapper.builder().build(), inboxMapper, transactionService);
    }

    @Test
    void validatesAndSubmitsConsumptionWithDeterministicOperationIdentity() {
        String payload = "{\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"cardId\":\"22222222-2222-2222-2222-222222222222\",\"amount\":\"10.00\","
                + "\"currency\":\"CNY\",\"sourceRef\":\"receipt-1\"}";
        String body = event(payload);
        when(inboxMapper.claim(eq("33333333-3333-3333-3333-333333333333"), eq("school-a"), eq("terminal-a"),
                eq(7L), any(), eq("school-a:terminal-a:33333333-3333-3333-3333-333333333333"), any()))
                .thenReturn(DeviceConsumptionInboxMapper.Claim.NEW);

        handler.handle(body.getBytes(StandardCharsets.UTF_8));

        ArgumentCaptor<com.onecard.account.api.dto.DebitFundsDTO> request = ArgumentCaptor.forClass(
                com.onecard.account.api.dto.DebitFundsDTO.class);
        verify(transactionService).submit(request.capture());
        org.assertj.core.api.Assertions.assertThat(request.getValue().operationId())
                .isEqualTo("school-a:terminal-a:33333333-3333-3333-3333-333333333333");
        org.assertj.core.api.Assertions.assertThat(request.getValue().sourceType()).isEqualTo("DEVICE_CONSUMPTION");
        verify(inboxMapper).processed(eq("33333333-3333-3333-3333-333333333333"), any());
    }

    @Test
    void doesNotRepeatAProcessedMessage() {
        String body = event("{\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"cardId\":\"22222222-2222-2222-2222-222222222222\",\"amount\":\"10.00\","
                + "\"currency\":\"CNY\"}");
        when(inboxMapper.claim(any(), any(), any(), anyLong(), any(), any(), any()))
                .thenReturn(DeviceConsumptionInboxMapper.Claim.DUPLICATE);

        handler.handle(body.getBytes(StandardCharsets.UTF_8));

        verify(transactionService, never()).submit(any());
    }

    @Test
    void recordsInboxFailureAndLeavesTheEventUnprocessedWhenDebitFails() {
        String body = event("{\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"cardId\":\"22222222-2222-2222-2222-222222222222\",\"amount\":\"10.00\","
                + "\"currency\":\"CNY\"}");
        when(inboxMapper.claim(eq("33333333-3333-3333-3333-333333333333"), eq("school-a"), eq("terminal-a"),
                eq(7L), any(), eq("school-a:terminal-a:33333333-3333-3333-3333-333333333333"), any()))
                .thenReturn(DeviceConsumptionInboxMapper.Claim.NEW);
        doThrow(new IllegalStateException("transaction service unavailable"))
                .when(transactionService).submit(any());

        assertThatThrownBy(() -> handler.handle(body.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("unavailable");

        verify(inboxMapper).failed(eq("33333333-3333-3333-3333-333333333333"),
                eq("IllegalStateException"), any());
        verify(inboxMapper, never()).processed(any(), any());
    }

    @Test
    void rejectsAChangedPayloadDigest() {
        String body = event("{\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"cardId\":\"22222222-2222-2222-2222-222222222222\",\"amount\":\"10.00\","
                + "\"currency\":\"CNY\"}").replace("payloadDigest\":\"", "payloadDigest\":\"a");

        assertThatThrownBy(() -> handler.handle(body.getBytes(StandardCharsets.UTF_8)))
                .hasMessageContaining("payload digest");
        verify(inboxMapper, never()).claim(any(), any(), any(), anyLong(), any(), any(), any());
    }

    @Test
    void rejectsAnEventLargerThanTheDeviceProtocolLimit() {
        byte[] oversizedEvent = new byte[256 * 1024 + 1];

        assertThatThrownBy(() -> handler.handle(oversizedEvent))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("256 KiB");
        verify(inboxMapper, never()).claim(any(), any(), any(), anyLong(), any(), any(), any());
        verify(transactionService, never()).submit(any());
    }

    @Test
    void recoveryCompletesAConsumptionEventAfterTransientRiskConfirmationFailure() throws Exception {
        var source = new SingleConnectionDataSource("jdbc:h2:mem:device_consumption_recovery_"
                + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(source);
        DeviceConsumptionInboxMapper inboxMapper = new DeviceConsumptionInboxMapper(jdbc);
        TransactionDebitMapper debitMapper = new TransactionDebitMapper(jdbc);
        TransactionRiskGate risk = org.mockito.Mockito.mock(TransactionRiskGate.class);
        AccountServiceClient account = org.mockito.Mockito.mock(AccountServiceClient.class);
        TransactionDebitService debitService = new TransactionDebitService(debitMapper, risk, account);
        DeviceConsumptionEventHandler eventHandler = new DeviceConsumptionEventHandler(JsonMapper.builder().build(),
                inboxMapper, debitService);
        String body = event("{\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"cardId\":\"22222222-2222-2222-2222-222222222222\",\"amount\":\"10.00\","
                + "\"currency\":\"CNY\",\"sourceRef\":\"recovery-receipt\"}");
        String operationId = "school-a:terminal-a:33333333-3333-3333-3333-333333333333";
        UUID journalId = UUID.randomUUID();
        when(risk.evaluate(any())).thenAnswer(invocation -> {
            var request = (com.onecard.risk.api.dto.EvaluateRiskDTO) invocation.getArgument(0);
            return Result.success(new RiskDecisionVO(request.operationId(), RiskDecision.PASS, "test", 1,
                    request.occurredAt(), true));
        });
        when(account.submitDebitCommand(any())).thenAnswer(invocation -> {
            DebitFundsDTO request = invocation.getArgument(0);
            return Result.success(new DebitCommandVO(request.operationId(), request.accountId(), request.amount(),
                    request.currency(), DebitCommandStatus.POSTED, null, journalId));
        });
        when(risk.confirm(eq(operationId), any())).thenReturn(Result.failure("RISK_UNAVAILABLE", "timeout"),
                Result.success(new RiskDecisionVO(operationId, RiskDecision.PASS, "POSTED", 1,
                        java.time.Instant.now(), false)));

        assertThat(eventHandler.handle(body.getBytes(StandardCharsets.UTF_8)))
                .isEqualTo(DeviceConsumptionEventHandler.HandleResult.PROCESSED);
        assertThat(debitMapper.find(operationId).state())
                .isEqualTo(com.onecard.transaction.entity.TransactionDebit.State.POSTED_PENDING_CONFIRMATION);
        assertThat(jdbc.queryForObject("SELECT processing_status FROM device_consumption_inbox WHERE message_id = ?",
                String.class, "33333333-3333-3333-3333-333333333333")).isEqualTo("PROCESSED");

        new TransactionRecoveryService(debitMapper, debitService,
                Clock.offset(Clock.systemUTC(), Duration.ofSeconds(31))).recoverNext();

        assertThat(debitMapper.find(operationId).state())
                .isEqualTo(com.onecard.transaction.entity.TransactionDebit.State.COMPLETED);
        assertThat(eventHandler.handle(body.getBytes(StandardCharsets.UTF_8)))
                .isEqualTo(DeviceConsumptionEventHandler.HandleResult.DUPLICATE);
        verify(account).submitDebitCommand(any());
        verify(risk, org.mockito.Mockito.times(2)).confirm(eq(operationId), any());
        source.destroy();
    }

    private static String event(String payload) {
        return "{\"tenantId\":\"school-a\",\"terminalId\":\"terminal-a\","
                + "\"messageId\":\"33333333-3333-3333-3333-333333333333\",\"schemaVersion\":1,"
                + "\"localSeqNo\":7,\"payloadDigest\":\"" + sha256(payload) + "\","
                + "\"issuedAt\":\"2026-11-30T00:00:00Z\",\"occurredAt\":\"2026-11-30T00:00:00Z\","
                + "\"eventType\":\"CONSUMPTION\",\"payload\":" + payload + "}";
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
