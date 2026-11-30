package com.onecard.device.service;

import com.onecard.common.exception.BizException;
import com.onecard.device.api.dto.DeviceProtocol;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.api.dto.DeviceType;
import com.onecard.device.dto.DeviceActivationDTO;
import com.onecard.device.entity.DeviceActivationProofRecord;
import com.onecard.device.entity.DeviceRecord;
import com.onecard.device.mapper.DeviceActivationMapper;
import com.onecard.device.mapper.DeviceAuditMapper;
import com.onecard.device.mapper.DeviceCertificateMapper;
import com.onecard.device.mapper.DeviceMessageSequenceMapper;
import com.onecard.device.mapper.DeviceNonceMapper;
import com.onecard.device.mapper.DeviceRegistryMapper;
import com.onecard.device.security.DeviceMessageVerificationService;
import com.onecard.device.security.VerifiedDeviceMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceActivationServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-30T04:00:00Z");
    private static final String TENANT_ID = "school-a";
    private static final String TERMINAL_ID = "terminal-a";
    private static final String PATH = "/api/device/v1/tenants/school-a/devices/terminal-a/activation";
    private static final UUID MESSAGE_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Mock
    private DeviceRegistryMapper registryMapper;

    @Mock
    private DeviceCertificateMapper certificateMapper;

    @Mock
    private DeviceNonceMapper nonceMapper;

    @Mock
    private DeviceMessageSequenceMapper sequenceMapper;

    @Mock
    private DeviceActivationMapper activationMapper;

    @Mock
    private DeviceAuditMapper auditMapper;

    @Mock
    private DeviceMessageVerificationService messageVerifier;

    private DeviceActivationService service;
    private X509Certificate certificate;
    private DeviceActivationDTO request;
    private byte[] rawBody;
    private ECPublicKey publicKey;

    @BeforeEach
    void setUp() throws Exception {
        service = new DeviceActivationService(registryMapper, certificateMapper, nonceMapper, auditMapper,
                messageVerifier, sequenceMapper, activationMapper, Clock.fixed(NOW, ZoneOffset.UTC));
        certificate = mock(X509Certificate.class);
        request = new DeviceActivationDTO(MESSAGE_ID, 1);
        rawBody = "{\"messageId\":\"11111111-1111-1111-1111-111111111111\",\"localSeqNo\":1}"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    @Test
    void activatesRegisteredDeviceOnlyAfterCurrentCertificateProofAndFreshNonce() throws Exception {
        stubCertificateEncoding();
        stubProofKey();
        when(registryMapper.findForUpdate(TENANT_ID, TERMINAL_ID)).thenReturn(device(DeviceStatus.REGISTERED));
        when(certificateMapper.matchesForActivation(eq(TENANT_ID), eq(TERMINAL_ID), any(), eq(NOW)))
                .thenReturn(true);
        when(messageVerifier.verify("POST", PATH, TENANT_ID, TERMINAL_ID, rawBody, nonce(), "signed-proof",
                publicKey)).thenReturn(new VerifiedDeviceMessage(MESSAGE_ID, 1, NOW, nonce(), "a".repeat(64)));
        when(nonceMapper.record(TENANT_ID, TERMINAL_ID, nonce(), NOW, NOW.plusSeconds(600))).thenReturn(true);
        when(sequenceMapper.lockNextExpected(TENANT_ID, TERMINAL_ID, NOW)).thenReturn(1L);
        when(activationMapper.findByMessage(TENANT_ID, TERMINAL_ID, MESSAGE_ID)).thenReturn(null);
        when(sequenceMapper.advanceNextExpected(TENANT_ID, TERMINAL_ID, 1, NOW)).thenReturn(2L);

        var result = service.activate(TENANT_ID, TERMINAL_ID, request, rawBody, nonce(), "signed-proof", certificate);

        assertThat(result.status()).isEqualTo(DeviceStatus.ACTIVE);
        assertThat(result.messageId()).isEqualTo(MESSAGE_ID);
        verify(registryMapper).updateStatus(TENANT_ID, TERMINAL_ID, DeviceStatus.ACTIVE, NOW);
        verify(auditMapper).append(TENANT_ID, TERMINAL_ID, "device", "DEVICE_ACTIVATED", "ACTIVE", null,
                "{\"messageId\":\"" + MESSAGE_ID + "\",\"localSeqNo\":1}");
        verify(sequenceMapper).reserve(TENANT_ID, TERMINAL_ID, 1, MESSAGE_ID.toString(), NOW);
        verify(activationMapper).insert(new DeviceActivationProofRecord(TENANT_ID, TERMINAL_ID, MESSAGE_ID, 1,
                "a".repeat(64), NOW));
        verify(sequenceMapper).advanceNextExpected(TENANT_ID, TERMINAL_ID, 1, NOW);
    }

    @Test
    void alreadyActiveDeviceCanSafelyRetryWithANewNonce() throws Exception {
        stubCertificateEncoding();
        stubProofKey();
        when(registryMapper.findForUpdate(TENANT_ID, TERMINAL_ID)).thenReturn(device(DeviceStatus.ACTIVE));
        when(certificateMapper.matchesForActivation(eq(TENANT_ID), eq(TERMINAL_ID), any(), eq(NOW)))
                .thenReturn(true);
        when(messageVerifier.verify("POST", PATH, TENANT_ID, TERMINAL_ID, rawBody, nonce(), "signed-proof",
                publicKey)).thenReturn(new VerifiedDeviceMessage(MESSAGE_ID, 1, NOW, nonce(), "a".repeat(64)));
        when(nonceMapper.record(TENANT_ID, TERMINAL_ID, nonce(), NOW, NOW.plusSeconds(600))).thenReturn(true);
        when(sequenceMapper.lockNextExpected(TENANT_ID, TERMINAL_ID, NOW)).thenReturn(2L);
        when(activationMapper.findByMessage(TENANT_ID, TERMINAL_ID, MESSAGE_ID))
                .thenReturn(new DeviceActivationProofRecord(TENANT_ID, TERMINAL_ID, MESSAGE_ID, 1,
                        "a".repeat(64), NOW.minusSeconds(30)));

        var result = service.activate(TENANT_ID, TERMINAL_ID, request, rawBody, nonce(), "signed-proof", certificate);

        assertThat(result.status()).isEqualTo(DeviceStatus.ACTIVE);
        assertThat(result.verifiedAt()).isEqualTo(NOW.minusSeconds(30));
        verify(registryMapper, never()).updateStatus(any(), any(), any(), any());
        verify(auditMapper, never()).append(any(), any(), any(), any(), any(), any(), any());
        verify(sequenceMapper, never()).reserve(any(), any(), anyLong(), any(), any());
    }

    @Test
    void rejectsSuspendedDeviceUntilAdministratorReturnsItToRegistered() throws Exception {
        when(registryMapper.findForUpdate(TENANT_ID, TERMINAL_ID)).thenReturn(device(DeviceStatus.SUSPENDED));

        assertThatThrownBy(() -> service.activate(TENANT_ID, TERMINAL_ID, request, rawBody, nonce(),
                "signed-proof", certificate))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("authentication");

        verify(certificateMapper, never()).matchesForActivation(any(), any(), any(), any());
    }

    @Test
    void rejectsCertificateThatIsNotTheCurrentRegisteredCredential() throws Exception {
        stubCertificateEncoding();
        when(registryMapper.findForUpdate(TENANT_ID, TERMINAL_ID)).thenReturn(device(DeviceStatus.REGISTERED));
        when(certificateMapper.matchesForActivation(eq(TENANT_ID), eq(TERMINAL_ID), any(), eq(NOW)))
                .thenReturn(false);

        assertThatThrownBy(() -> service.activate(TENANT_ID, TERMINAL_ID, request, rawBody, nonce(),
                "signed-proof", certificate))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("authentication");

        verify(messageVerifier, never()).verify(any(), any(), any(), any(), any(), any(), any(), any());
        verify(nonceMapper, never()).record(any(), any(), any(), any(), any());
    }

    @Test
    void rejectsReusedNonceWithoutChangingRegistryState() throws Exception {
        stubCertificateEncoding();
        stubProofKey();
        when(registryMapper.findForUpdate(TENANT_ID, TERMINAL_ID)).thenReturn(device(DeviceStatus.REGISTERED));
        when(certificateMapper.matchesForActivation(eq(TENANT_ID), eq(TERMINAL_ID), any(), eq(NOW)))
                .thenReturn(true);
        when(messageVerifier.verify("POST", PATH, TENANT_ID, TERMINAL_ID, rawBody, nonce(), "signed-proof",
                publicKey)).thenReturn(new VerifiedDeviceMessage(MESSAGE_ID, 1, NOW, nonce(), "a".repeat(64)));
        when(nonceMapper.record(TENANT_ID, TERMINAL_ID, nonce(), NOW, NOW.plusSeconds(600))).thenReturn(false);

        assertThatThrownBy(() -> service.activate(TENANT_ID, TERMINAL_ID, request, rawBody, nonce(),
                "signed-proof", certificate))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("already used");

        verify(registryMapper, never()).updateStatus(any(), any(), any(), any());
        verify(auditMapper, never()).append(any(), any(), any(), any(), any(), any(), any());
        verify(sequenceMapper, never()).reserve(any(), any(), anyLong(), any(), any());
    }

    @Test
    void rejectsSignedIdentityThatDoesNotMatchTheActivationBody() throws Exception {
        stubCertificateEncoding();
        stubProofKey();
        when(registryMapper.findForUpdate(TENANT_ID, TERMINAL_ID)).thenReturn(device(DeviceStatus.REGISTERED));
        when(certificateMapper.matchesForActivation(eq(TENANT_ID), eq(TERMINAL_ID), any(), eq(NOW)))
                .thenReturn(true);
        when(messageVerifier.verify("POST", PATH, TENANT_ID, TERMINAL_ID, rawBody, nonce(), "signed-proof",
                publicKey)).thenReturn(new VerifiedDeviceMessage(MESSAGE_ID, 2, NOW, nonce(), "a".repeat(64)));

        assertThatThrownBy(() -> service.activate(TENANT_ID, TERMINAL_ID, request, rawBody, nonce(),
                "signed-proof", certificate))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("identity");

        verify(nonceMapper, never()).record(any(), any(), any(), any(), any());
        verify(registryMapper, never()).updateStatus(any(), any(), any(), any());
    }

    @Test
    void rejectsProofSequenceThatWouldLeaveTheDeviceMessageCursorWithAGap() throws Exception {
        stubCertificateEncoding();
        stubProofKey();
        byte[] proofWithSecondSequence = "{\"messageId\":\"11111111-1111-1111-1111-111111111111\",\"localSeqNo\":2}"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        when(registryMapper.findForUpdate(TENANT_ID, TERMINAL_ID)).thenReturn(device(DeviceStatus.REGISTERED));
        when(certificateMapper.matchesForActivation(eq(TENANT_ID), eq(TERMINAL_ID), any(), eq(NOW)))
                .thenReturn(true);
        when(messageVerifier.verify("POST", PATH, TENANT_ID, TERMINAL_ID, proofWithSecondSequence, nonce(), "signed-proof",
                publicKey)).thenReturn(new VerifiedDeviceMessage(MESSAGE_ID, 2, NOW, nonce(), "a".repeat(64)));
        when(nonceMapper.record(TENANT_ID, TERMINAL_ID, nonce(), NOW, NOW.plusSeconds(600))).thenReturn(true);
        when(sequenceMapper.lockNextExpected(TENANT_ID, TERMINAL_ID, NOW)).thenReturn(1L);
        when(activationMapper.findByMessage(TENANT_ID, TERMINAL_ID, MESSAGE_ID)).thenReturn(null);

        assertThatThrownBy(() -> service.activate(TENANT_ID, TERMINAL_ID,
                new DeviceActivationDTO(MESSAGE_ID, 2), proofWithSecondSequence, nonce(), "signed-proof", certificate))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("next expected");

        verify(sequenceMapper, never()).reserve(any(), any(), anyLong(), any(), any());
        verify(registryMapper, never()).updateStatus(any(), any(), any(), any());
    }

    private static DeviceRecord device(DeviceStatus status) {
        return new DeviceRecord(TENANT_ID, TERMINAL_ID, DeviceType.CONSUMPTION, DeviceProtocol.HTTP_JSON,
                "a".repeat(64), "01A4F0", NOW.plusSeconds(3600), status, NOW.minusSeconds(60), NOW.minusSeconds(30));
    }

    private void stubCertificateEncoding() throws Exception {
        when(certificate.getEncoded()).thenReturn("device-certificate".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private void stubProofKey() {
        publicKey = mock(ECPublicKey.class);
        when(certificate.getPublicKey()).thenReturn(publicKey);
    }

    private static String nonce() {
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("activation-nonce-123".getBytes());
    }
}
