package com.onecard.device.service;

import com.onecard.common.exception.BizException;
import com.onecard.device.api.dto.DeviceProtocol;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.api.dto.DeviceStateSignalType;
import com.onecard.device.api.dto.DeviceType;
import com.onecard.device.dto.DeviceHeartbeatDTO;
import com.onecard.device.entity.DeviceConnectionRecord;
import com.onecard.device.entity.DeviceHeartbeatRecord;
import com.onecard.device.entity.DeviceRecord;
import com.onecard.device.mapper.DeviceAuditMapper;
import com.onecard.device.mapper.DeviceCertificateMapper;
import com.onecard.device.mapper.DeviceHeartbeatMapper;
import com.onecard.device.mapper.DeviceMessageSequenceMapper;
import com.onecard.device.mapper.DeviceNonceMapper;
import com.onecard.device.mapper.DeviceRegistryMapper;
import com.onecard.device.security.DeviceMessageVerificationService;
import com.onecard.device.security.VerifiedDeviceMessage;
import com.onecard.device.vo.DeviceConnectionStatus;
import com.onecard.device.vo.DeviceHeartbeatReceiptStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.security.interfaces.ECPublicKey;
import java.security.cert.X509Certificate;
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
import static org.mockito.Mockito.mock;

@ExtendWith(MockitoExtension.class)
class DeviceHeartbeatServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-29T10:00:00Z");

    @Mock
    private DeviceHeartbeatMapper heartbeatMapper;

    @Mock
    private DeviceMessageSequenceMapper sequenceMapper;

    @Mock
    private DeviceRegistryMapper registryMapper;

    @Mock
    private DeviceCertificateMapper certificateMapper;

    @Mock
    private DeviceNonceMapper nonceMapper;

    @Mock
    private DeviceAuditMapper auditMapper;

    @Mock
    private DeviceMessageVerificationService messageVerifier;

    @Mock
    private DeviceSignalOutboxWriter signalOutboxWriter;

    private DeviceHeartbeatService service;

    @BeforeEach
    void setUp() {
        service = new DeviceHeartbeatService(heartbeatMapper, sequenceMapper, registryMapper, certificateMapper, nonceMapper,
                auditMapper, messageVerifier, Clock.fixed(NOW, ZoneOffset.UTC), 90, signalOutboxWriter);
    }

    @Test
    void acceptsAndPersistsTheFirstAuthenticatedHeartbeat() throws Exception {
        UUID messageId = UUID.randomUUID();
        DeviceHeartbeatDTO request = request(messageId, 1, "firmware-1");
        X509Certificate certificate = certificate();
        when(registryMapper.findForUpdate("school-a", "terminal-a")).thenReturn(device(DeviceStatus.ACTIVE));
        when(certificateMapper.matchesForProtocol(eq("school-a"), eq("terminal-a"), any(), eq(NOW)))
                .thenReturn(true);
        when(messageVerifier.verify(eq("POST"), eq("/api/device/v1/tenants/school-a/devices/terminal-a/heartbeat"),
                eq("school-a"), eq("terminal-a"), any(), eq("nonce-value"), eq("signature-value"), any()))
                .thenReturn(new VerifiedDeviceMessage(messageId, 1, NOW, "nonce-value", "a".repeat(64)));
        when(nonceMapper.record("school-a", "terminal-a", "nonce-value", NOW,
                NOW.plusSeconds(600))).thenReturn(true);
        when(heartbeatMapper.findByMessage("school-a", "terminal-a", messageId)).thenReturn(null);
        when(heartbeatMapper.findBySequence("school-a", "terminal-a", 1)).thenReturn(null);
        when(heartbeatMapper.findConnectionForUpdate("school-a", "terminal-a")).thenReturn(null);

        var receipt = service.submit("school-a", "terminal-a", request, new byte[]{1}, "nonce-value",
                "signature-value", certificate);

        assertThat(receipt.receiptStatus()).isEqualTo(DeviceHeartbeatReceiptStatus.ACCEPTED);
        assertThat(receipt.connectionStatus()).isEqualTo(DeviceConnectionStatus.ONLINE);
        assertThat(receipt.lastLocalSeqNo()).isEqualTo(1);
        ArgumentCaptor<DeviceHeartbeatRecord> heartbeat = ArgumentCaptor.forClass(DeviceHeartbeatRecord.class);
        verify(heartbeatMapper).insertHeartbeat(heartbeat.capture());
        assertThat(heartbeat.getValue().payloadDigest()).isEqualTo("a".repeat(64));
        verify(heartbeatMapper).insertConnection(any(DeviceConnectionRecord.class), eq(NOW));
        verify(signalOutboxWriter).stateChanged(eq("school-a"), eq("terminal-a"),
                eq(DeviceStateSignalType.CONNECTION_ONLINE), eq(1L), eq(null), eq(NOW));
        verify(auditMapper, never()).append(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void persistsOlderOutOfOrderHeartbeatWithoutRegressingConnectionSnapshot() throws Exception {
        UUID messageId = UUID.randomUUID();
        DeviceHeartbeatDTO request = request(messageId, 4, "firmware-old");
        X509Certificate certificate = certificate();
        DeviceConnectionRecord current = new DeviceConnectionRecord("school-a", "terminal-a", UUID.randomUUID(),
                5, "HTTP_JSON_V1", "firmware-new", NOW.minusSeconds(1));
        when(registryMapper.findForUpdate("school-a", "terminal-a")).thenReturn(device(DeviceStatus.ACTIVE));
        when(certificateMapper.matchesForProtocol(eq("school-a"), eq("terminal-a"), any(), eq(NOW)))
                .thenReturn(true);
        when(messageVerifier.verify(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new VerifiedDeviceMessage(messageId, 4, NOW, "nonce-value", "b".repeat(64)));
        when(nonceMapper.record("school-a", "terminal-a", "nonce-value", NOW,
                NOW.plusSeconds(600))).thenReturn(true);
        when(heartbeatMapper.findByMessage("school-a", "terminal-a", messageId)).thenReturn(null);
        when(heartbeatMapper.findBySequence("school-a", "terminal-a", 4)).thenReturn(null);
        when(heartbeatMapper.findConnectionForUpdate("school-a", "terminal-a")).thenReturn(current);

        var receipt = service.submit("school-a", "terminal-a", request, new byte[]{2}, "nonce-value",
                "signature-value", certificate);

        assertThat(receipt.receiptStatus()).isEqualTo(DeviceHeartbeatReceiptStatus.STALE);
        assertThat(receipt.lastLocalSeqNo()).isEqualTo(5);
        assertThat(receipt.connectionStatus()).isEqualTo(DeviceConnectionStatus.ONLINE);
        ArgumentCaptor<DeviceHeartbeatRecord> heartbeat = ArgumentCaptor.forClass(DeviceHeartbeatRecord.class);
        verify(heartbeatMapper).insertHeartbeat(heartbeat.capture());
        assertThat(heartbeat.getValue().receiptStatus()).isEqualTo(DeviceHeartbeatReceiptStatus.STALE);
        verify(heartbeatMapper, never()).updateConnection(any(), any());
        verify(heartbeatMapper, never()).insertConnection(any(), any());
    }

    @Test
    void reportsOfflineAfterTheConfiguredHeartbeatWindow() {
        when(registryMapper.find("school-a", "terminal-a")).thenReturn(device(DeviceStatus.ACTIVE));
        when(heartbeatMapper.findConnection("school-a", "terminal-a"))
                .thenReturn(new DeviceConnectionRecord("school-a", "terminal-a", UUID.randomUUID(), 3,
                        "HTTP_JSON_V1", "firmware-1", NOW.minusSeconds(91)));

        var connection = service.getConnection("school-a", "terminal-a");

        assertThat(connection.connectionStatus()).isEqualTo(DeviceConnectionStatus.OFFLINE);
        assertThat(connection.lastLocalSeqNo()).isEqualTo(3);
    }

    @Test
    void getConnectionReturnsNotFoundForUnknownDevice() {
        when(registryMapper.find("school-a", "missing")).thenReturn(null);

        assertThatThrownBy(() -> service.getConnection("school-a", "missing"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("not found");
    }

    private static DeviceHeartbeatDTO request(UUID messageId, long sequence, String firmwareVersion) {
        return new DeviceHeartbeatDTO(messageId, 1, sequence, "HTTP_JSON_V1", firmwareVersion);
    }

    private static DeviceRecord device(DeviceStatus status) {
        return new DeviceRecord("school-a", "terminal-a", DeviceType.CONSUMPTION, DeviceProtocol.HTTP_JSON,
                "a".repeat(64), "01A4F0", NOW.plusSeconds(1000), status, NOW, NOW);
    }

    private static X509Certificate certificate() throws Exception {
        X509Certificate certificate = mock(X509Certificate.class);
        when(certificate.getEncoded()).thenReturn("test-cert".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        when(certificate.getPublicKey()).thenReturn(mock(ECPublicKey.class));
        return certificate;
    }
}
