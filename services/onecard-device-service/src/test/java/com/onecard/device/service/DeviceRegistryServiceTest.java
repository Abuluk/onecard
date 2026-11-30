package com.onecard.device.service;

import com.onecard.common.exception.BizException;
import com.onecard.device.api.dto.DeviceProtocol;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.api.dto.DeviceType;
import com.onecard.device.dto.DeviceLifecycleDTO;
import com.onecard.device.dto.DeviceManagementReasonCode;
import com.onecard.device.dto.RotateDeviceCertificateDTO;
import com.onecard.device.entity.DeviceManagementOperation;
import com.onecard.device.entity.DeviceRecord;
import com.onecard.device.mapper.DeviceAuditMapper;
import com.onecard.device.mapper.DeviceCertificateMapper;
import com.onecard.device.mapper.DeviceManagementOperationMapper;
import com.onecard.device.mapper.DeviceRegistryMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceRegistryServiceTest {

    @Mock
    private DeviceRegistryMapper registryMapper;

    @Mock
    private DeviceAuditMapper auditMapper;

    @Mock
    private DeviceCertificateMapper certificateMapper;

    @Mock
    private DeviceManagementOperationMapper operationMapper;

    private DeviceRegistryService service;

    @BeforeEach
    void setUp() {
        service = new DeviceRegistryService(registryMapper, auditMapper, certificateMapper, operationMapper, 300);
    }

    @Test
    void suspendsAndPersistsTheOriginalOperationResult() {
        DeviceRecord registered = device(DeviceStatus.REGISTERED, fingerprint('a'));
        when(registryMapper.findForUpdate("school-a", "terminal-a")).thenReturn(registered);
        when(operationMapper.find("school-a", "terminal-a", "suspend-key-1")).thenReturn(null);

        var result = service.suspend("school-a", "terminal-a", "suspend-key-1",
                new DeviceLifecycleDTO(DeviceManagementReasonCode.SECURITY_CONCERN), "device-provisioner");

        assertThat(result.status()).isEqualTo(DeviceStatus.SUSPENDED);
        verify(registryMapper).updateStatus("school-a", "terminal-a", DeviceStatus.SUSPENDED, result.updatedAt());
        ArgumentCaptor<DeviceManagementOperation> operation = ArgumentCaptor.forClass(DeviceManagementOperation.class);
        verify(operationMapper).insert(operation.capture());
        assertThat(operation.getValue().resultStatus()).isEqualTo(DeviceStatus.SUSPENDED);
        verify(auditMapper).append("school-a", "terminal-a", "device-provisioner", "DEVICE_SUSPEND",
                "SUSPENDED", null, "{\"reasonCode\":\"SECURITY_CONCERN\"}");
    }

    @Test
    void identicalManagementRetryReturnsStoredSnapshotWithoutWritingAgain() {
        DeviceRecord registered = device(DeviceStatus.REGISTERED, fingerprint('b'));
        when(registryMapper.findForUpdate("school-a", "terminal-a")).thenReturn(registered, registered);
        when(operationMapper.find("school-a", "terminal-a", "suspend-key-2")).thenReturn(null);
        service.suspend("school-a", "terminal-a", "suspend-key-2",
                new DeviceLifecycleDTO(DeviceManagementReasonCode.MAINTENANCE), "device-provisioner");
        ArgumentCaptor<DeviceManagementOperation> operation = ArgumentCaptor.forClass(DeviceManagementOperation.class);
        verify(operationMapper).insert(operation.capture());
        when(operationMapper.find("school-a", "terminal-a", "suspend-key-2")).thenReturn(operation.getValue());

        var replay = service.suspend("school-a", "terminal-a", "suspend-key-2",
                new DeviceLifecycleDTO(DeviceManagementReasonCode.MAINTENANCE), "device-provisioner");

        assertThat(replay.status()).isEqualTo(DeviceStatus.SUSPENDED);
        verify(registryMapper, org.mockito.Mockito.times(1)).updateStatus(any(), any(), any(), any());
        verify(operationMapper).insert(any());
    }

    @Test
    void cannotSuspendARevokedDevice() {
        when(registryMapper.findForUpdate("school-a", "terminal-a"))
                .thenReturn(device(DeviceStatus.REVOKED, fingerprint('c')));
        when(operationMapper.find("school-a", "terminal-a", "suspend-key-3")).thenReturn(null);

        assertThatThrownBy(() -> service.suspend("school-a", "terminal-a", "suspend-key-3",
                new DeviceLifecycleDTO(DeviceManagementReasonCode.SECURITY_CONCERN), "device-provisioner"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("revoked");

        verify(operationMapper, never()).insert(any());
    }

    @Test
    void resumesSuspendedDeviceToRegisteredSoItMustProvePossessionAgain() {
        DeviceRecord suspended = device(DeviceStatus.SUSPENDED, fingerprint('f'));
        when(registryMapper.findForUpdate("school-a", "terminal-a")).thenReturn(suspended);
        when(operationMapper.find("school-a", "terminal-a", "resume-key-1")).thenReturn(null);

        var result = service.resume("school-a", "terminal-a", "resume-key-1",
                new DeviceLifecycleDTO(DeviceManagementReasonCode.MAINTENANCE), "device-provisioner");

        assertThat(result.status()).isEqualTo(DeviceStatus.REGISTERED);
        verify(registryMapper).updateStatus("school-a", "terminal-a", DeviceStatus.REGISTERED, result.updatedAt());
        verify(operationMapper).insert(any(DeviceManagementOperation.class));
        verify(auditMapper).append("school-a", "terminal-a", "device-provisioner", "DEVICE_RESUME",
                "REGISTERED", null, "{\"reasonCode\":\"MAINTENANCE\"}");
    }

    @Test
    void cannotResumeAnActiveDevice() {
        when(registryMapper.findForUpdate("school-a", "terminal-a"))
                .thenReturn(device(DeviceStatus.ACTIVE, fingerprint('1')));
        when(operationMapper.find("school-a", "terminal-a", "resume-key-2")).thenReturn(null);

        assertThatThrownBy(() -> service.resume("school-a", "terminal-a", "resume-key-2",
                new DeviceLifecycleDTO(DeviceManagementReasonCode.MAINTENANCE), "device-provisioner"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("suspended");

        verify(registryMapper, never()).updateStatus(any(), any(), any(), any());
        verify(operationMapper, never()).insert(any());
    }

    @Test
    void rotatesActiveDeviceCertificateAndKeepsDeviceActiveForTheOverlapWindow() {
        DeviceRecord current = device(DeviceStatus.ACTIVE, fingerprint('d'));
        when(registryMapper.findForUpdate("school-a", "terminal-a")).thenReturn(current);
        when(operationMapper.find("school-a", "terminal-a", "rotate-key-1")).thenReturn(null);
        when(certificateMapper.fingerprintExists(fingerprint('e'))).thenReturn(false);
        when(certificateMapper.replaceCurrent(eq("school-a"), eq("terminal-a"), eq(fingerprint('d')),
                any(Instant.class), any(Instant.class)))
                .thenReturn(1);
        RotateDeviceCertificateDTO request = new RotateDeviceCertificateDTO(fingerprint('e'), "02B5A1",
                Instant.parse("2031-11-27T00:00:00Z"), DeviceManagementReasonCode.MAINTENANCE);

        var result = service.rotateCertificate("school-a", "terminal-a", "rotate-key-1", request,
                "device-provisioner");

        assertThat(result.status()).isEqualTo(DeviceStatus.ACTIVE);
        assertThat(result.certificateFingerprint()).isEqualTo(fingerprint('e'));
        verify(registryMapper).updateCertificate("school-a", "terminal-a", fingerprint('e'), "02B5A1",
                request.certificateNotAfter(), DeviceStatus.ACTIVE, result.updatedAt());
        ArgumentCaptor<Instant> overlapUntil = ArgumentCaptor.forClass(Instant.class);
        verify(certificateMapper).replaceCurrent(eq("school-a"), eq("terminal-a"), eq(fingerprint('d')),
                overlapUntil.capture(), eq(result.updatedAt()));
        assertThat(overlapUntil.getValue()).isEqualTo(result.updatedAt().plusSeconds(300));
        verify(certificateMapper).insertCurrent(any(DeviceRecord.class));
    }

    @Test
    void missingDeviceFailsBeforeAnyManagementWrite() {
        when(registryMapper.findForUpdate("school-a", "missing")).thenReturn(null);

        assertThatThrownBy(() -> service.revoke("school-a", "missing", "revoke-key-1",
                new DeviceLifecycleDTO(DeviceManagementReasonCode.DEVICE_REPORTED_LOST), "device-provisioner"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("not found");

        verify(operationMapper, never()).insert(any());
        verify(auditMapper, never()).append(any(), any(), any(), any(), any(), any(), any());
    }

    private static DeviceRecord device(DeviceStatus status, String fingerprint) {
        Instant now = Instant.parse("2026-11-27T00:00:00Z");
        return new DeviceRecord("school-a", "terminal-a", DeviceType.CONSUMPTION, DeviceProtocol.HTTP_JSON,
                fingerprint, "01A4F0", Instant.parse("2030-11-27T00:00:00Z"), status, now, now);
    }

    private static String fingerprint(char value) {
        return String.valueOf(value).repeat(64);
    }
}
