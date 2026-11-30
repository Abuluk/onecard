package com.onecard.device.service;

import com.onecard.common.exception.BizException;
import com.onecard.device.api.dto.DeviceProtocol;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.api.dto.DeviceType;
import com.onecard.device.entity.DeviceOutboxReplayOperation;
import com.onecard.device.entity.DeviceOutboxState;
import com.onecard.device.entity.DeviceRecord;
import com.onecard.device.mapper.DeviceAuditMapper;
import com.onecard.device.mapper.DeviceOutboxMapper;
import com.onecard.device.mapper.DeviceOutboxReplayMapper;
import com.onecard.device.mapper.DeviceRegistryMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceOutboxReplayServiceTest {

    private static final String TENANT_ID = "school-a";
    private static final String TERMINAL_ID = "terminal-a";
    private static final String IDEMPOTENCY_KEY = "replay-key-01";
    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");

    @Mock
    private DeviceOutboxMapper outboxMapper;

    @Mock
    private DeviceOutboxReplayMapper replayMapper;

    @Mock
    private DeviceRegistryMapper registryMapper;

    @Mock
    private DeviceAuditMapper auditMapper;

    private DeviceOutboxReplayService service;

    @BeforeEach
    void setUp() {
        service = new DeviceOutboxReplayService(outboxMapper, replayMapper, registryMapper, auditMapper,
                Clock.fixed(NOW, ZoneOffset.UTC));
        when(registryMapper.findForUpdate(TENANT_ID, TERMINAL_ID)).thenReturn(device());
    }

    @Test
    void requeuesManualReviewEventAndAuditsThePreviousAttemptCount() {
        UUID eventId = UUID.randomUUID();
        when(replayMapper.find(TENANT_ID, TERMINAL_ID, IDEMPOTENCY_KEY)).thenReturn(null);
        when(outboxMapper.findForReplayForUpdate(TENANT_ID, TERMINAL_ID, eventId)).thenReturn(
                new DeviceOutboxState(eventId, TENANT_ID, TERMINAL_ID, "MANUAL_REVIEW", 20, "IOException"));
        when(outboxMapper.queueManualReviewReplay(TENANT_ID, TERMINAL_ID, eventId, NOW)).thenReturn(1);

        DeviceOutboxReplayOutcome outcome = service.replay(TENANT_ID, TERMINAL_ID, eventId, IDEMPOTENCY_KEY,
                "device-provisioner");

        assertThat(outcome.accepted()).isTrue();
        assertThat(outcome.replay().status()).isEqualTo("PENDING");
        assertThat(outcome.replay().previousAttempts()).isEqualTo(20);
        ArgumentCaptor<DeviceOutboxReplayOperation> operation = ArgumentCaptor.forClass(DeviceOutboxReplayOperation.class);
        verify(replayMapper).insert(operation.capture());
        assertThat(operation.getValue().eventId()).isEqualTo(eventId);
        verify(auditMapper).append(eq(TENANT_ID), eq(TERMINAL_ID), eq("device-provisioner"),
                eq("DEVICE_OUTBOX_REPLAYED"), eq("PENDING"), eq(null), any());
    }

    @Test
    void identicalIdempotencyRetryReturnsOriginalReplayWithoutChangingOutboxAgain() {
        UUID eventId = UUID.randomUUID();
        DeviceOutboxReplayOperation existing = new DeviceOutboxReplayOperation(TENANT_ID, TERMINAL_ID,
                IDEMPOTENCY_KEY, eventId, "device-provisioner", 20, NOW);
        when(replayMapper.find(TENANT_ID, TERMINAL_ID, IDEMPOTENCY_KEY)).thenReturn(existing);

        DeviceOutboxReplayOutcome outcome = service.replay(TENANT_ID, TERMINAL_ID, eventId, IDEMPOTENCY_KEY,
                "device-provisioner");

        assertThat(outcome.accepted()).isFalse();
        assertThat(outcome.replay().previousAttempts()).isEqualTo(20);
        verify(outboxMapper, never()).findForReplayForUpdate(any(), any(), any());
        verify(outboxMapper, never()).queueManualReviewReplay(any(), any(), any(), any());
        verify(auditMapper, never()).append(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void rejectsReusingReplayKeyForAnotherEvent() {
        UUID requestedEventId = UUID.randomUUID();
        DeviceOutboxReplayOperation existing = new DeviceOutboxReplayOperation(TENANT_ID, TERMINAL_ID,
                IDEMPOTENCY_KEY, UUID.randomUUID(), "device-provisioner", 20, NOW);
        when(replayMapper.find(TENANT_ID, TERMINAL_ID, IDEMPOTENCY_KEY)).thenReturn(existing);

        assertThatThrownBy(() -> service.replay(TENANT_ID, TERMINAL_ID, requestedEventId, IDEMPOTENCY_KEY,
                "device-provisioner"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("Idempotency key");
        verify(outboxMapper, never()).findForReplayForUpdate(any(), any(), any());
    }

    @Test
    void refusesToReplayAnEventThatIsNotInManualReview() {
        UUID eventId = UUID.randomUUID();
        when(replayMapper.find(TENANT_ID, TERMINAL_ID, IDEMPOTENCY_KEY)).thenReturn(null);
        when(outboxMapper.findForReplayForUpdate(TENANT_ID, TERMINAL_ID, eventId)).thenReturn(
                new DeviceOutboxState(eventId, TENANT_ID, TERMINAL_ID, "PENDING", 2, null));

        assertThatThrownBy(() -> service.replay(TENANT_ID, TERMINAL_ID, eventId, IDEMPOTENCY_KEY,
                "device-provisioner"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("manual review");
        verify(outboxMapper, never()).queueManualReviewReplay(any(), any(), any(), any());
        verify(replayMapper, never()).insert(any());
    }

    private static DeviceRecord device() {
        return new DeviceRecord(TENANT_ID, TERMINAL_ID, DeviceType.CONSUMPTION, DeviceProtocol.HTTP_JSON,
                "a".repeat(64), "01A4F0", Instant.parse("2030-11-27T00:00:00Z"), DeviceStatus.ACTIVE, NOW, NOW);
    }
}
