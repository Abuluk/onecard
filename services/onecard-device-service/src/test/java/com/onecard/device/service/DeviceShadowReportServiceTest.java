package com.onecard.device.service;

import com.onecard.device.api.dto.DeviceProtocol;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.api.dto.DeviceStateSignalType;
import com.onecard.device.api.dto.DeviceType;
import com.onecard.device.dto.DeviceShadowReportDTO;
import com.onecard.device.entity.DeviceRecord;
import com.onecard.device.entity.DeviceShadowRecord;
import com.onecard.device.mapper.DeviceAuditMapper;
import com.onecard.device.mapper.DeviceCertificateMapper;
import com.onecard.device.mapper.DeviceMessageSequenceMapper;
import com.onecard.device.mapper.DeviceNonceMapper;
import com.onecard.device.mapper.DeviceRegistryMapper;
import com.onecard.device.mapper.DeviceShadowMapper;
import com.onecard.device.mapper.DeviceShadowReportMapper;
import com.onecard.device.security.DeviceMessageVerificationService;
import com.onecard.device.security.VerifiedDeviceMessage;
import com.onecard.device.vo.DeviceShadowReportReceiptStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import java.security.cert.X509Certificate;
import java.security.interfaces.ECPublicKey;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceShadowReportServiceTest {

    @Mock
    private DeviceShadowReportMapper reportMapper;
    @Mock
    private DeviceMessageSequenceMapper sequenceMapper;
    @Mock
    private DeviceRegistryMapper registryMapper;
    @Mock
    private DeviceCertificateMapper certificateMapper;
    @Mock
    private DeviceNonceMapper nonceMapper;
    @Mock
    private DeviceShadowMapper shadowMapper;
    @Mock
    private DeviceAuditMapper auditMapper;
    @Mock
    private DeviceMessageVerificationService messageVerifier;
    @Mock
    private DeviceSignalOutboxWriter signalOutboxWriter;

    private DeviceShadowReportService service;
    private final Instant now = Instant.parse("2026-11-30T00:00:00Z");
    private final UUID messageId = UUID.fromString("caa57c8c-757a-4ed4-8382-57a79af02854");
    private final X509Certificate certificate = mock(X509Certificate.class);
    private final ECPublicKey publicKey = mock(ECPublicKey.class);

    @BeforeEach
    void setUp() throws Exception {
        JsonMapper jsonMapper = JsonMapper.builder().build();
        service = new DeviceShadowReportService(reportMapper, sequenceMapper, registryMapper, certificateMapper, nonceMapper,
                shadowMapper, auditMapper, messageVerifier, new DevicePayloadCodec(jsonMapper),
                Clock.fixed(now, ZoneOffset.UTC), signalOutboxWriter);
        when(certificate.getEncoded()).thenReturn(new byte[] {1, 2, 3});
        when(certificate.getPublicKey()).thenReturn(publicKey);
        when(certificateMapper.matchesForProtocol(eq("school-a"), eq("terminal-a"), any(), eq(now))).thenReturn(true);
        when(registryMapper.findForUpdate("school-a", "terminal-a")).thenReturn(device());
        when(messageVerifier.verify(eq("POST"), eq("/api/device/v1/tenants/school-a/devices/terminal-a/shadow/reports"),
                eq("school-a"), eq("terminal-a"), any(), eq("nonce"), eq("signature"), any()))
                .thenReturn(new VerifiedDeviceMessage(messageId, 43, now, "nonce", "body-digest"));
        when(nonceMapper.record(eq("school-a"), eq("terminal-a"), eq("nonce"), eq(now), any())).thenReturn(true);
    }

    @Test
    void acceptsNewerReportedStateAndAdvancesTheShadow() throws Exception {
        DeviceShadowReportDTO request = request(12, "{\"clockSynchronized\":true}");
        when(reportMapper.findByMessage("school-a", "terminal-a", messageId)).thenReturn(null);
        when(reportMapper.findBySequence("school-a", "terminal-a", 43)).thenReturn(null);
        when(shadowMapper.findForUpdate("school-a", "terminal-a")).thenReturn(shadow(11));
        when(shadowMapper.updateReported(eq("school-a"), eq("terminal-a"), eq(11L), eq(12L), any(), any(), eq(now)))
                .thenReturn(1);
        when(reportMapper.tryInsert(any())).thenReturn(true);

        var receipt = service.submit("school-a", "terminal-a", request, "{}".getBytes(), "nonce", "signature",
                certificate);

        assertThat(receipt.receiptStatus()).isEqualTo(DeviceShadowReportReceiptStatus.ACCEPTED);
        assertThat(receipt.reportedVersion()).isEqualTo(12);
        org.mockito.Mockito.verify(signalOutboxWriter).stateChanged(eq("school-a"), eq("terminal-a"),
                eq(DeviceStateSignalType.REPORTED_SHADOW_UPDATED), eq(12L), any(), eq(now));
    }

    @Test
    void storesOlderReportAsStaleWithoutChangingTheShadow() throws Exception {
        DeviceShadowReportDTO request = request(10, "{\"clockSynchronized\":false}");
        when(reportMapper.findByMessage("school-a", "terminal-a", messageId)).thenReturn(null);
        when(reportMapper.findBySequence("school-a", "terminal-a", 43)).thenReturn(null);
        when(shadowMapper.findForUpdate("school-a", "terminal-a")).thenReturn(shadow(11));
        when(reportMapper.tryInsert(any())).thenReturn(true);

        var receipt = service.submit("school-a", "terminal-a", request, "{}".getBytes(), "nonce", "signature",
                certificate);

        assertThat(receipt.receiptStatus()).isEqualTo(DeviceShadowReportReceiptStatus.STALE);
        assertThat(receipt.reportedVersion()).isEqualTo(10);
    }

    @Test
    void rejectsDifferentStateAtTheCurrentReportedVersion() throws Exception {
        DeviceShadowReportDTO request = request(11, "{\"clockSynchronized\":false}");
        when(reportMapper.findByMessage("school-a", "terminal-a", messageId)).thenReturn(null);
        when(reportMapper.findBySequence("school-a", "terminal-a", 43)).thenReturn(null);
        when(shadowMapper.findForUpdate("school-a", "terminal-a")).thenReturn(shadow(11));

        assertThatThrownBy(() -> service.submit("school-a", "terminal-a", request, "{}".getBytes(),
                "nonce", "signature", certificate))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("conflicts");
    }

    private static DeviceShadowReportDTO request(long version, String state) throws Exception {
        return new DeviceShadowReportDTO(UUID.fromString("caa57c8c-757a-4ed4-8382-57a79af02854"), 1, 43, version,
                JsonMapper.builder().build().readTree(state));
    }

    private static DeviceRecord device() {
        return new DeviceRecord("school-a", "terminal-a", DeviceType.CONSUMPTION, DeviceProtocol.HTTP_JSON,
                "a".repeat(64), "01A4F0", Instant.parse("2030-11-27T00:00:00Z"), DeviceStatus.ACTIVE,
                Instant.parse("2026-11-27T00:00:00Z"), Instant.parse("2026-11-27T00:00:00Z"));
    }

    private static DeviceShadowRecord shadow(long reportedVersion) {
        Instant timestamp = Instant.parse("2026-11-29T00:00:00Z");
        return new DeviceShadowRecord("school-a", "terminal-a", 12, "{\"mode\":\"normal\"}", "a".repeat(64),
                timestamp, reportedVersion, "{}", "b".repeat(64), timestamp);
    }
}
