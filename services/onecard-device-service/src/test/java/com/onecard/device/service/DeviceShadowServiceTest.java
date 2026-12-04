package com.onecard.device.service;

import com.onecard.common.exception.BizException;
import com.onecard.device.api.dto.DeviceProtocol;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.api.dto.DeviceType;
import com.onecard.device.dto.SetDeviceShadowDTO;
import com.onecard.device.entity.DeviceRecord;
import com.onecard.device.entity.DeviceShadowOperationRecord;
import com.onecard.device.entity.DeviceShadowRecord;
import com.onecard.device.mapper.DeviceAuditMapper;
import com.onecard.device.mapper.DeviceRegistryMapper;
import com.onecard.device.mapper.DeviceShadowMapper;
import com.onecard.device.api.dto.DeviceStateSignalType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceShadowServiceTest {

    @Mock
    private DeviceShadowMapper shadowMapper;

    @Mock
    private DeviceRegistryMapper registryMapper;

    @Mock
    private DeviceAuditMapper auditMapper;

    @Mock
    private DeviceSignalOutboxWriter signalOutboxWriter;

    private DevicePayloadCodec payloadCodec;
    private DeviceShadowService service;

    @BeforeEach
    void setUp() {
        payloadCodec = new DevicePayloadCodec(JsonMapper.builder().build());
        service = new DeviceShadowService(shadowMapper, registryMapper, auditMapper, payloadCodec,
                JsonMapper.builder().build(), Clock.systemUTC(), signalOutboxWriter);
    }

    @Test
    void updatesDesiredStateWithAnExpectedVersionAndStoresAnIdempotentResult() throws Exception {
        SetDeviceShadowDTO request = new SetDeviceShadowDTO(0L,
                JsonMapper.builder().build().readTree("{\"brightness\":70}"));
        when(registryMapper.findForUpdate("school-a", "terminal-a")).thenReturn(device(DeviceStatus.ACTIVE));
        when(shadowMapper.findOperation("school-a", "terminal-a", "shadow-key-1")).thenReturn(null);
        when(shadowMapper.findForUpdate("school-a", "terminal-a")).thenReturn(shadow(0, "{}", "{}"));
        when(shadowMapper.updateDesired(eq("school-a"), eq("terminal-a"), eq(0L), eq(1L), any(), any(),
                any(Instant.class))).thenReturn(1);

        var result = service.setDesired("school-a", "terminal-a", "shadow-key-1", request, "device-provisioner");

        assertThat(result.desiredVersion()).isEqualTo(1);
        assertThat(result.desiredState().get("brightness").intValue()).isEqualTo(70);
        ArgumentCaptor<DeviceShadowOperationRecord> operation = ArgumentCaptor.forClass(DeviceShadowOperationRecord.class);
        verify(shadowMapper).insertOperation(operation.capture());
        assertThat(operation.getValue().resultVersion()).isEqualTo(1);
        verify(auditMapper).append(eq("school-a"), eq("terminal-a"), eq("device-provisioner"),
                eq("DEVICE_SHADOW_DESIRED_UPDATED"), eq("1"), any(), any());
        verify(signalOutboxWriter).stateChanged(eq("school-a"), eq("terminal-a"),
                eq(DeviceStateSignalType.DESIRED_SHADOW_UPDATED), eq(1L), any(), any(Instant.class));
    }

    @Test
    void replaysTheOriginalDesiredStateResultForTheSameIdempotentRequest() throws Exception {
        SetDeviceShadowDTO request = new SetDeviceShadowDTO(0L,
                JsonMapper.builder().build().readTree("{\"brightness\":70}"));
        DeviceShadowOperationRecord operation = operation(request);
        when(registryMapper.findForUpdate("school-a", "terminal-a")).thenReturn(device(DeviceStatus.ACTIVE));
        when(shadowMapper.findOperation("school-a", "terminal-a", "shadow-key-2")).thenReturn(operation);

        var result = service.setDesired("school-a", "terminal-a", "shadow-key-2", request, "device-provisioner");

        assertThat(result.desiredVersion()).isEqualTo(1);
        assertThat(result.desiredState().get("brightness").intValue()).isEqualTo(70);
        verify(shadowMapper, never()).updateDesired(any(), any(), anyLong(), anyLong(), any(), any(), any());
        verify(shadowMapper, never()).insertOperation(any());
    }

    @Test
    void rejectsAStaleExpectedVersionWithoutUpdatingDesiredState() throws Exception {
        SetDeviceShadowDTO request = new SetDeviceShadowDTO(0L,
                JsonMapper.builder().build().readTree("{\"brightness\":70}"));
        when(registryMapper.findForUpdate("school-a", "terminal-a")).thenReturn(device(DeviceStatus.ACTIVE));
        when(shadowMapper.findOperation("school-a", "terminal-a", "shadow-key-3")).thenReturn(null);
        when(shadowMapper.findForUpdate("school-a", "terminal-a")).thenReturn(shadow(1, "{}", "{}"));

        assertThatThrownBy(() -> service.setDesired("school-a", "terminal-a", "shadow-key-3", request,
                "device-provisioner"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("shadow version");
        verify(shadowMapper, never()).updateDesired(any(), any(), anyLong(), anyLong(), any(), any(), any());
    }

    @Test
    void replaysACompletedUpdateAfterTheDeviceIsRevoked() throws Exception {
        SetDeviceShadowDTO request = new SetDeviceShadowDTO(0L,
                JsonMapper.builder().build().readTree("{\"brightness\":70}"));
        when(registryMapper.findForUpdate("school-a", "terminal-a")).thenReturn(device(DeviceStatus.REVOKED));
        when(shadowMapper.findOperation("school-a", "terminal-a", "shadow-key-2")).thenReturn(operation(request));

        var result = service.setDesired("school-a", "terminal-a", "shadow-key-2", request, "device-provisioner");

        assertThat(result.desiredVersion()).isEqualTo(1);
        verify(shadowMapper, never()).ensureState(any(), any(), any(), any(), any());
    }

    @Test
    void rejectsANewUpdateForARevokedDevice() throws Exception {
        SetDeviceShadowDTO request = new SetDeviceShadowDTO(0L,
                JsonMapper.builder().build().readTree("{\"brightness\":70}"));
        when(registryMapper.findForUpdate("school-a", "terminal-a")).thenReturn(device(DeviceStatus.REVOKED));
        when(shadowMapper.findOperation("school-a", "terminal-a", "shadow-key-revoked")).thenReturn(null);

        assertThatThrownBy(() -> service.setDesired("school-a", "terminal-a", "shadow-key-revoked", request,
                "device-provisioner"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("revoked");
        verify(shadowMapper, never()).ensureState(any(), any(), any(), any(), any());
    }

    @Test
    void rejectsVersionExhaustionWithoutWrappingTheDesiredVersion() throws Exception {
        SetDeviceShadowDTO request = new SetDeviceShadowDTO(Long.MAX_VALUE,
                JsonMapper.builder().build().readTree("{\"brightness\":70}"));
        when(registryMapper.findForUpdate("school-a", "terminal-a")).thenReturn(device(DeviceStatus.ACTIVE));
        when(shadowMapper.findOperation("school-a", "terminal-a", "shadow-key-exhausted")).thenReturn(null);
        when(shadowMapper.findForUpdate("school-a", "terminal-a"))
                .thenReturn(shadow(Long.MAX_VALUE, "{}", "{}"));

        assertThatThrownBy(() -> service.setDesired("school-a", "terminal-a", "shadow-key-exhausted", request,
                "device-provisioner"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("exhausted");
        verify(shadowMapper, never()).updateDesired(any(), any(), anyLong(), anyLong(), any(), any(), any());
    }

    private DeviceShadowOperationRecord operation(SetDeviceShadowDTO request) throws Exception {
        String stateJson = payloadCodec.canonicalJson(request.desiredState());
        String digest = payloadCodec.sha256(stateJson);
        return new DeviceShadowOperationRecord("school-a", "terminal-a", "shadow-key-2",
                payloadCodec.sha256("0\0" + stateJson), 1, stateJson, digest,
                Instant.parse("2026-11-29T10:00:00Z"));
    }

    private static DeviceShadowRecord shadow(long desiredVersion, String desiredState, String reportedState) {
        Instant now = Instant.parse("2026-11-29T10:00:00Z");
        return new DeviceShadowRecord("school-a", "terminal-a", desiredVersion, desiredState, "a".repeat(64), now,
                0, reportedState, "b".repeat(64), now);
    }

    private static DeviceRecord device(DeviceStatus status) {
        Instant now = Instant.parse("2026-11-29T10:00:00Z");
        return new DeviceRecord("school-a", "terminal-a", DeviceType.CONSUMPTION, DeviceProtocol.HTTP_JSON,
                "a".repeat(64), "01A4F0", now.plusSeconds(1000), status, now, now);
    }
}
