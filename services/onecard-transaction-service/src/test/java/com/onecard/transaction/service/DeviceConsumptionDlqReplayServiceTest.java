package com.onecard.transaction.service;

import com.onecard.device.api.dto.DeviceEventDTO;
import com.onecard.device.api.dto.DeviceEventType;
import com.onecard.transaction.entity.DeviceConsumptionDlqReplayOperation;
import com.onecard.transaction.mapper.DeviceConsumptionDlqReplayMapper;
import com.onecard.transaction.service.DeviceConsumptionDeadLetterReader.DeadLetterMessage;
import com.onecard.transaction.vo.DeviceConsumptionDlqReplayVO;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceConsumptionDlqReplayServiceTest {

    private static final UUID MESSAGE_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");

    @Mock
    private DeviceConsumptionDeadLetterReader deadLetterReader;

    @Mock
    private DeviceConsumptionDlqReplayMapper replayMapper;

    @Mock
    private DeviceConsumptionEventHandler eventHandler;

    private DeviceConsumptionDlqReplayService service;
    private SimpleMeterRegistry meterRegistry;
    private byte[] body;
    private DeviceEventDTO event;

    @BeforeEach
    void setUp() throws Exception {
        meterRegistry = new SimpleMeterRegistry();
        service = new DeviceConsumptionDlqReplayService(deadLetterReader, replayMapper, eventHandler,
                Clock.fixed(NOW, ZoneOffset.UTC), meterRegistry);
        body = "original-broker-event-body".getBytes(StandardCharsets.UTF_8);
        event = new DeviceEventDTO("school-a", "terminal-a", MESSAGE_ID, 1, 7, "a".repeat(64), NOW, NOW,
                DeviceEventType.CONSUMPTION, JsonMapper.builder().build().readTree("{}"));
    }

    @Test
    void replaysOnlyTheOriginalDlqBodyAndPersistsTheOperatorAudit() {
        givenReplaySource();
        when(replayMapper.find("replay-key-001")).thenReturn(null,
                operation("IN_PROGRESS", 1, NOW.plusSeconds(120), null),
                operation("REPLAYED", 1, null, null));
        when(eventHandler.validate(body)).thenReturn(event);
        when(eventHandler.handle(body)).thenReturn(DeviceConsumptionEventHandler.HandleResult.PROCESSED);
        when(replayMapper.complete(eq("replay-key-001"), eq("REPLAYED"), eq(null), any())).thenReturn(1);

        DeviceConsumptionDlqReplayVO result = service.replay(MESSAGE_ID, "replay-key-001", "dlq-operator");

        assertThat(result.messageId()).isEqualTo(MESSAGE_ID);
        assertThat(result.replayStatus()).isEqualTo("REPLAYED");
        assertThat(result.attempt()).isEqualTo(1);
        assertThat(replayCount("REPLAYED")).isEqualTo(1);
        ArgumentCaptor<DeviceConsumptionDlqReplayOperation> audit =
                ArgumentCaptor.forClass(DeviceConsumptionDlqReplayOperation.class);
        verify(replayMapper).insert(audit.capture(), eq(NOW));
        assertThat(audit.getValue().messageId()).isEqualTo(MESSAGE_ID);
        assertThat(audit.getValue().actorClientId()).isEqualTo("dlq-operator");
        assertThat(audit.getValue().payloadDigest()).hasSize(64);
        verify(eventHandler).handle(body);
        verify(replayMapper).complete("replay-key-001", "REPLAYED", null, NOW);
    }

    @Test
    void returnsTheStoredResultForAnIdenticalIdempotencyKey() {
        when(replayMapper.find("replay-key-001")).thenReturn(operation("REPLAYED", 1, null, null));

        DeviceConsumptionDlqReplayVO result = service.replay(MESSAGE_ID, "replay-key-001", "dlq-operator");

        assertThat(result.replayStatus()).isEqualTo("REPLAYED");
        assertThat(replayCount("REPLAYED")).isZero();
        verify(deadLetterReader, never()).find(any());
        verify(eventHandler, never()).handle(any());
    }

    @Test
    void countsAReplayAsDuplicateWhenTheInboxAlreadyProcessedTheEvent() {
        givenReplaySource();
        when(replayMapper.find("replay-key-001")).thenReturn(null,
                operation("IN_PROGRESS", 1, NOW.plusSeconds(120), null),
                operation("DUPLICATE", 1, null, null));
        when(eventHandler.validate(body)).thenReturn(event);
        when(eventHandler.handle(body)).thenReturn(DeviceConsumptionEventHandler.HandleResult.DUPLICATE);
        when(replayMapper.complete(eq("replay-key-001"), eq("DUPLICATE"), eq(null), any())).thenReturn(1);

        DeviceConsumptionDlqReplayVO result = service.replay(MESSAGE_ID, "replay-key-001", "dlq-operator");

        assertThat(result.replayStatus()).isEqualTo("DUPLICATE");
        assertThat(replayCount("DUPLICATE")).isEqualTo(1);
        assertThat(replayCount("REPLAYED")).isZero();
    }

    @Test
    void rejectsReuseOfAnIdempotencyKeyForAnotherMessage() {
        when(replayMapper.find("replay-key-001")).thenReturn(new DeviceConsumptionDlqReplayOperation(
                "replay-key-001", UUID.randomUUID(), "broker-id", "onecard-device-consumption", "b".repeat(64),
                "dlq-operator", "trace-1", "REPLAYED", 1, null, NOW, null));

        assertThatThrownBy(() -> service.replay(MESSAGE_ID, "replay-key-001", "dlq-operator"))
                .isInstanceOf(com.onecard.common.exception.BizException.class)
                .hasMessageContaining("Idempotency");
        verify(deadLetterReader, never()).find(any());
    }

    @Test
    void recordsFailureTypeWithoutReturningThePayloadOrExceptionMessage() {
        givenReplaySource();
        when(replayMapper.find("replay-key-001")).thenReturn(null,
                operation("IN_PROGRESS", 1, NOW.plusSeconds(120), null),
                operation("FAILED", 1, null, "IllegalStateException"));
        when(eventHandler.validate(body)).thenReturn(event);
        when(eventHandler.handle(body)).thenThrow(new IllegalStateException("sensitive downstream detail"));
        when(replayMapper.complete(eq("replay-key-001"), eq("FAILED"), eq("IllegalStateException"), any()))
                .thenReturn(1);

        DeviceConsumptionDlqReplayVO result = service.replay(MESSAGE_ID, "replay-key-001", "dlq-operator");

        assertThat(result.replayStatus()).isEqualTo("FAILED");
        assertThat(result.failureType()).isEqualTo("IllegalStateException");
        assertThat(result.toString()).doesNotContain("sensitive downstream detail");
        assertThat(replayCount("FAILED")).isEqualTo(1);
        verify(replayMapper).complete("replay-key-001", "FAILED", "IllegalStateException", NOW);
    }

    private double replayCount(String result) {
        return meterRegistry.get("onecard_transaction_device_consumption_dlq_replays_total")
                .tag("result", result).counter().count();
    }

    private void givenReplaySource() {
        when(deadLetterReader.find(MESSAGE_ID)).thenReturn(Optional.of(new DeadLetterMessage("broker-id",
                MESSAGE_ID.toString(), "onecard-device-consumption", body)));
    }

    private DeviceConsumptionDlqReplayOperation operation(String status, int attempt, Instant leaseUntil,
            String failureType) {
        return new DeviceConsumptionDlqReplayOperation("replay-key-001", MESSAGE_ID, "broker-id",
                "onecard-device-consumption", "a".repeat(64), "dlq-operator", "trace-1", status, attempt,
                leaseUntil, "IN_PROGRESS".equals(status) ? null : NOW, failureType);
    }
}
