package com.onecard.device.service;

import com.onecard.common.exception.BizException;
import com.onecard.device.api.dto.DeviceCommandStatus;
import com.onecard.device.api.dto.DeviceProtocol;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.api.dto.DeviceType;
import com.onecard.device.dto.CreateDeviceCommandDTO;
import com.onecard.device.entity.DeviceCommandDeliveryRecord;
import com.onecard.device.entity.DeviceCommandRecord;
import com.onecard.device.entity.DeviceRecord;
import com.onecard.device.entity.DeviceShadowRecord;
import com.onecard.device.mapper.DeviceAuditMapper;
import com.onecard.device.mapper.DeviceCommandMapper;
import com.onecard.device.mapper.DeviceRegistryMapper;
import com.onecard.device.mapper.DeviceShadowMapper;
import com.onecard.device.vo.DeviceCommandDeliveryVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceCommandServiceTest {

    @Mock
    private DeviceCommandMapper commandMapper;

    @Mock
    private DeviceRegistryMapper registryMapper;

    @Mock
    private DeviceShadowMapper shadowMapper;

    @Mock
    private DeviceAuditMapper auditMapper;

    @Mock
    private DeviceSignalOutboxWriter signalOutboxWriter;

    private DeviceCommandService service;

    @BeforeEach
    void setUp() {
        JsonMapper jsonMapper = JsonMapper.builder().build();
        service = new DeviceCommandService(commandMapper, registryMapper, shadowMapper, auditMapper,
                new DevicePayloadCodec(jsonMapper), signalOutboxWriter);
    }

    @Test
    void createsVersionedCommandForActiveDevice() throws Exception {
        DeviceRecord device = device(DeviceStatus.ACTIVE);
        when(registryMapper.findForUpdate("school-a", "terminal-a")).thenReturn(device);
        when(commandMapper.findByIdempotencyKey("school-a", "terminal-a", "command-key-1")).thenReturn(null);
        when(commandMapper.ensureVersionCursor("school-a", "terminal-a")).thenReturn(1L);

        var outcome = service.create("school-a", "terminal-a", "command-key-1", request(), "provisioner");

        assertThat(outcome.created()).isTrue();
        assertThat(outcome.command().commandVersion()).isEqualTo(1L);
        assertThat(outcome.command().status()).isEqualTo(DeviceCommandStatus.PENDING);
        assertThat(outcome.command().payloadDigest()).hasSize(64);
        ArgumentCaptor<DeviceCommandRecord> command = ArgumentCaptor.forClass(DeviceCommandRecord.class);
        verify(commandMapper).insert(command.capture());
        assertThat(command.getValue().createdBy()).isEqualTo("provisioner");
        assertThat(command.getValue().requestDigest()).hasSize(64);
        assertThat(command.getValue().commandVersion()).isEqualTo(1L);
        verify(signalOutboxWriter).commandCreated(eq(command.getValue()), any(Instant.class));
        verify(auditMapper).append("school-a", "terminal-a", "provisioner", "DEVICE_COMMAND_CREATED", "PENDING",
                null, "{\"commandId\":\"" + command.getValue().commandId() + "\",\"commandVersion\":1,"
                        + "\"payloadDigest\":\"" + command.getValue().payloadDigest() + "\"}");
    }

    @Test
    void returnsFinalCommandStatusWithoutLockingOrChangingTheCommand() {
        UUID commandId = UUID.randomUUID();
        Instant now = Instant.parse("2026-11-27T00:00:00Z");
        DeviceCommandRecord command = new DeviceCommandRecord("school-a", "terminal-a", commandId,
                "command-key-status", "SYNC_CLOCK", 7, null, now.plusSeconds(300), "b".repeat(64), "{}",
                DeviceCommandStatus.DEAD_LETTERED, "provisioner", "c".repeat(64), null, null, null, null,
                6, now, null, now, now);
        when(commandMapper.findByCommandId("school-a", "terminal-a", commandId)).thenReturn(command);

        var status = service.getStatus("school-a", "terminal-a", commandId);

        assertThat(status.status()).isEqualTo(DeviceCommandStatus.DEAD_LETTERED);
        assertThat(status.commandVersion()).isEqualTo(7);
        assertThat(status.deliveryAttempts()).isEqualTo(6);
        verify(commandMapper).findByCommandId("school-a", "terminal-a", commandId);
    }

    @Test
    void returnsNotFoundWhenCommandStatusDoesNotExist() {
        UUID commandId = UUID.randomUUID();
        when(commandMapper.findByCommandId("school-a", "terminal-a", commandId)).thenReturn(null);

        assertThatThrownBy(() -> service.getStatus("school-a", "terminal-a", commandId))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("not found");
    }

    @Test
    void returnsOrderedDeliveryHistoryOnlyForAnExistingCommand() {
        UUID commandId = UUID.randomUUID();
        Instant now = Instant.parse("2026-11-27T00:00:00Z");
        DeviceCommandRecord command = new DeviceCommandRecord("school-a", "terminal-a", commandId,
                "command-key-delivery-history", "SYNC_CLOCK", 7, null, now.plusSeconds(300),
                "b".repeat(64), "{}", DeviceCommandStatus.DEAD_LETTERED, "provisioner", "c".repeat(64),
                null, null, null, null, 2, now, null, now, now);
        List<DeviceCommandDeliveryRecord> records = List.of(
                new DeviceCommandDeliveryRecord(1, "RETRY_WAIT", now.plusSeconds(60), null,
                        "ACK_TIMEOUT", now, now.plusSeconds(60)),
                new DeviceCommandDeliveryRecord(2, "DEAD_LETTERED", now.plusSeconds(120), "d".repeat(64),
                        "ACK_TIMEOUT", now.plusSeconds(61), now.plusSeconds(120)));
        when(commandMapper.findByCommandId("school-a", "terminal-a", commandId)).thenReturn(command);
        when(commandMapper.findDeliveryHistory("school-a", "terminal-a", commandId,
                DeviceCommandDeliveryPolicy.MAX_ATTEMPTS)).thenReturn(records);

        List<DeviceCommandDeliveryVO> deliveries = service.getDeliveries("school-a", "terminal-a", commandId);

        assertThat(deliveries).extracting(DeviceCommandDeliveryVO::attemptNumber).containsExactly(1, 2);
        assertThat(deliveries.get(1).responseDigest()).isEqualTo("d".repeat(64));
        assertThat(deliveries.get(0).failureType()).isEqualTo("ACK_TIMEOUT");
        verify(commandMapper).findDeliveryHistory("school-a", "terminal-a", commandId,
                DeviceCommandDeliveryPolicy.MAX_ATTEMPTS);
    }

    @Test
    void doesNotReadDeliveryHistoryWhenCommandDoesNotExist() {
        UUID commandId = UUID.randomUUID();
        when(commandMapper.findByCommandId("school-a", "terminal-a", commandId)).thenReturn(null);

        assertThatThrownBy(() -> service.getDeliveries("school-a", "terminal-a", commandId))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("not found");

        verify(commandMapper, never()).findDeliveryHistory(any(), any(), any(), anyInt());
    }

    @Test
    void sameIdempotencyKeyReturnsOriginalCommandForSameRequest() throws Exception {
        CreateDeviceCommandDTO request = new CreateDeviceCommandDTO("SYNC_CLOCK", null,
                Instant.parse("2020-01-01T00:00:00Z"), JsonMapper.builder().build().readTree("{\"epoch\":1}"));
        DeviceCommandRecord original = commandRecord(request, "command-key-2");
        when(registryMapper.findForUpdate("school-a", "terminal-a")).thenReturn(device(DeviceStatus.SUSPENDED));
        when(commandMapper.findByIdempotencyKey("school-a", "terminal-a", "command-key-2"))
                .thenReturn(original);

        var outcome = service.create("school-a", "terminal-a", "command-key-2", request, "provisioner");

        assertThat(outcome.created()).isFalse();
        assertThat(outcome.command().commandId()).isEqualTo(original.commandId());
        verify(commandMapper, never()).insert(any());
    }

    @Test
    void rejectsIdempotencyKeyReuseWithDifferentCommandContent() throws Exception {
        DeviceCommandRecord original = commandRecord(request(), "command-key-3");
        when(registryMapper.findForUpdate("school-a", "terminal-a")).thenReturn(device(DeviceStatus.ACTIVE));
        when(commandMapper.findByIdempotencyKey("school-a", "terminal-a", "command-key-3"))
                .thenReturn(original);
        CreateDeviceCommandDTO changedRequest = new CreateDeviceCommandDTO("SYNC_CLOCK", null,
                Instant.now().plusSeconds(300), JsonMapper.builder().build().readTree("{\"epoch\":2}"));

        assertThatThrownBy(() -> service.create("school-a", "terminal-a", "command-key-3", changedRequest,
                "provisioner"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("Idempotency");
    }

    @Test
    void treatsReorderedJsonObjectPropertiesAsTheSameCommandContent() throws Exception {
        Instant expiresAt = Instant.now().plusSeconds(300);
        CreateDeviceCommandDTO originalRequest = new CreateDeviceCommandDTO("SYNC_CLOCK", null, expiresAt,
                JsonMapper.builder().build().readTree("{\"epoch\":1,\"zone\":\"UTC\"}"));
        CreateDeviceCommandDTO reorderedRequest = new CreateDeviceCommandDTO("SYNC_CLOCK", null, expiresAt,
                JsonMapper.builder().build().readTree("{\"zone\":\"UTC\",\"epoch\":1}"));
        DeviceCommandRecord original = commandRecord(originalRequest, "command-key-json-order");
        when(registryMapper.findForUpdate("school-a", "terminal-a")).thenReturn(device(DeviceStatus.SUSPENDED));
        when(commandMapper.findByIdempotencyKey("school-a", "terminal-a", "command-key-json-order"))
                .thenReturn(original);

        var outcome = service.create("school-a", "terminal-a", "command-key-json-order", reorderedRequest,
                "provisioner");

        assertThat(outcome.created()).isFalse();
        assertThat(outcome.command().commandId()).isEqualTo(original.commandId());
        verify(commandMapper, never()).insert(any());
    }

    @Test
    void refusesCommandsForNonActiveDevices() throws Exception {
        when(registryMapper.findForUpdate("school-a", "terminal-a")).thenReturn(device(DeviceStatus.SUSPENDED));

        assertThatThrownBy(() -> service.create("school-a", "terminal-a", "command-key-4", request(),
                "provisioner"))
                .isInstanceOf(BizException.class);
        verify(commandMapper, never()).insert(any());
    }

    @Test
    void returnsNotFoundForUnknownDevice() throws Exception {
        when(registryMapper.findForUpdate("school-a", "missing")).thenReturn(null);

        assertThatThrownBy(() -> service.create("school-a", "missing", "command-key-5", request(), "provisioner"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("not found");
        verify(commandMapper, never()).insert(any());
    }

    @Test
    void rejectsCommandWhenExpectedShadowVersionIsStale() throws Exception {
        when(registryMapper.findForUpdate("school-a", "terminal-a")).thenReturn(device(DeviceStatus.ACTIVE));
        when(commandMapper.findByIdempotencyKey("school-a", "terminal-a", "command-key-shadow")).thenReturn(null);
        when(shadowMapper.findForUpdate("school-a", "terminal-a")).thenReturn(shadow(2));
        CreateDeviceCommandDTO shadowCommand = new CreateDeviceCommandDTO("SYNC_CLOCK", 3L,
                Instant.now().plusSeconds(300), JsonMapper.builder().build().readTree("{\"epoch\":1}"));

        assertThatThrownBy(() -> service.create("school-a", "terminal-a", "command-key-shadow", shadowCommand,
                "provisioner"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("shadow version");
        verify(shadowMapper).ensureState(eq("school-a"), eq("terminal-a"), eq("{}"), any(), any());
        verify(commandMapper, never()).ensureVersionCursor("school-a", "terminal-a");
        verify(commandMapper, never()).insert(any());
    }

    @Test
    void storesTheExpectedShadowVersionOnACommand() throws Exception {
        when(registryMapper.findForUpdate("school-a", "terminal-a")).thenReturn(device(DeviceStatus.ACTIVE));
        when(commandMapper.findByIdempotencyKey("school-a", "terminal-a", "command-key-shadow-current"))
                .thenReturn(null);
        when(shadowMapper.findForUpdate("school-a", "terminal-a")).thenReturn(shadow(3));
        when(commandMapper.ensureVersionCursor("school-a", "terminal-a")).thenReturn(1L);
        CreateDeviceCommandDTO request = new CreateDeviceCommandDTO("SYNC_CLOCK", 3L,
                Instant.now().plusSeconds(300), JsonMapper.builder().build().readTree("{\"epoch\":1}"));

        var outcome = service.create("school-a", "terminal-a", "command-key-shadow-current", request,
                "provisioner");

        assertThat(outcome.command().expectedShadowVersion()).isEqualTo(3L);
        ArgumentCaptor<DeviceCommandRecord> command = ArgumentCaptor.forClass(DeviceCommandRecord.class);
        verify(commandMapper).insert(command.capture());
        assertThat(command.getValue().expectedShadowVersion()).isEqualTo(3L);
    }

    @Test
    void rejectsCommandPayloadLargerThan256KiB() throws Exception {
        when(registryMapper.findForUpdate("school-a", "terminal-a")).thenReturn(device(DeviceStatus.ACTIVE));
        CreateDeviceCommandDTO oversized = new CreateDeviceCommandDTO("SYNC_CLOCK", null,
                Instant.now().plusSeconds(300), JsonMapper.builder().build()
                        .readTree("{\"value\":\"" + "a".repeat(262144) + "\"}"));

        assertThatThrownBy(() -> service.create("school-a", "terminal-a", "command-key-large", oversized,
                "provisioner"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("256 KiB");
        verify(commandMapper, never()).ensureVersionCursor("school-a", "terminal-a");
        verify(commandMapper, never()).insert(any());
    }

    @Test
    void cancelsPendingCommandIdempotently() throws Exception {
        DeviceCommandRecord original = commandRecord(request(), "command-key-cancel");
        when(commandMapper.findByCommandIdForUpdate("school-a", "terminal-a", original.commandId()))
                .thenReturn(original);
        when(commandMapper.cancel(eq(original.commandId()), eq("school-a"), eq("terminal-a"), any())).thenReturn(1);

        var cancelled = service.cancel("school-a", "terminal-a", original.commandId(), "provisioner");

        assertThat(cancelled.status()).isEqualTo(DeviceCommandStatus.CANCELLED);
        verify(auditMapper).append(eq("school-a"), eq("terminal-a"), eq("provisioner"),
                eq("DEVICE_COMMAND_CANCELLED"), eq("CANCELLED"), eq((String) null), any());
    }

    @Test
    void returnsCancelledCommandWithoutChangingItOnRetry() throws Exception {
        DeviceCommandRecord original = new DeviceCommandRecord("school-a", "terminal-a", UUID.randomUUID(),
                "command-key-cancelled", "SYNC_CLOCK", 1, null, Instant.now().plusSeconds(300),
                "b".repeat(64), "{}", DeviceCommandStatus.CANCELLED, "provisioner", "c".repeat(64),
                null, null, null, null, 0, Instant.now(), null, Instant.now(), Instant.now());
        when(commandMapper.findByCommandIdForUpdate("school-a", "terminal-a", original.commandId()))
                .thenReturn(original);

        var cancelled = service.cancel("school-a", "terminal-a", original.commandId(), "provisioner");

        assertThat(cancelled.status()).isEqualTo(DeviceCommandStatus.CANCELLED);
        verify(commandMapper, never()).cancel(any(), any(), any(), any());
    }

    @Test
    void refusesCancellationAfterAcknowledgement() throws Exception {
        DeviceCommandRecord original = new DeviceCommandRecord("school-a", "terminal-a", UUID.randomUUID(),
                "command-key-acknowledged", "SYNC_CLOCK", 1, null, Instant.now().plusSeconds(300),
                "b".repeat(64), "{}", DeviceCommandStatus.ACKNOWLEDGED, "provisioner", "c".repeat(64),
                com.onecard.device.api.dto.DeviceCommandAckResult.APPLIED, "d".repeat(64), "{}", Instant.now(),
                0, Instant.now(), null, Instant.now(), Instant.now());
        when(commandMapper.findByCommandIdForUpdate("school-a", "terminal-a", original.commandId()))
                .thenReturn(original);

        assertThatThrownBy(() -> service.cancel("school-a", "terminal-a", original.commandId(), "provisioner"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("no longer cancellable");
    }

    private static CreateDeviceCommandDTO request() throws Exception {
        return new CreateDeviceCommandDTO("SYNC_CLOCK", null, Instant.now().plusSeconds(300),
                JsonMapper.builder().build().readTree("{\"epoch\":1}"));
    }

    private static DeviceRecord device(DeviceStatus status) {
        Instant now = Instant.parse("2026-11-27T00:00:00Z");
        return new DeviceRecord("school-a", "terminal-a", DeviceType.CONSUMPTION, DeviceProtocol.HTTP_JSON,
                "a".repeat(64), "01A4F0", Instant.parse("2030-11-27T00:00:00Z"), status, now, now);
    }

    private static DeviceShadowRecord shadow(long desiredVersion) {
        Instant now = Instant.parse("2026-11-27T00:00:00Z");
        return new DeviceShadowRecord("school-a", "terminal-a", desiredVersion, "{}", "a".repeat(64), now,
                0, "{}", "b".repeat(64), null);
    }

    private static DeviceCommandRecord commandRecord(CreateDeviceCommandDTO request, String idempotencyKey)
            throws Exception {
        String payload = JsonMapper.builder().build().writeValueAsString(request.payload());
        Instant expiresAt = request.expiresAt().truncatedTo(ChronoUnit.MICROS);
        String requestDigest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(("SYNC_CLOCK\0\0" + expiresAt + "\0" + payload).getBytes(StandardCharsets.UTF_8)));
        return new DeviceCommandRecord("school-a", "terminal-a", UUID.randomUUID(), idempotencyKey,
                "SYNC_CLOCK", 1, null, expiresAt,
                "b".repeat(64), payload, DeviceCommandStatus.PENDING, "provisioner",
                requestDigest, null, null, null, null, 0, Instant.now(), null, Instant.now(), Instant.now());
    }
}
