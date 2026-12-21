package com.onecard.device;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.onecard.device.api.dto.DeviceEventType;
import com.onecard.device.entity.DeviceOutboxEvent;
import com.onecard.device.mapper.DeviceOutboxMapper;
import com.onecard.device.service.DeviceActivationService;
import com.onecard.device.service.DeviceOutboxRelay;
import com.onecard.device.service.DeviceOutboxReplayService;
import com.onecard.device.dto.DeviceActivationDTO;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.common.message.Message;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.cert.CertificateEncodingException;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

@SpringBootTest(properties = {
        "onecard.device.protocol.enabled=true",
        "springdoc.api-docs.enabled=true",
        "onecard.security.issuer-uri=http://issuer.test/realms/onecard-dev",
        "onecard.security.audience=onecard-device-service",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://127.0.0.1:1/jwks"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DeviceProtocolApiTest {

    private static final String TENANT_ID = "school-a";
    private static final String TERMINAL_ID = "terminal-protocol-01";
    private static final String PATH = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID
            + "/events";
    private static final Instant NOW = Instant.parse("2026-11-27T02:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DeviceActivationService activationService;

    @Autowired
    private DeviceOutboxReplayService outboxReplayService;

    @Autowired
    private DeviceOutboxMapper outboxMapper;

    private KeyPair keyPair;
    private X509Certificate certificate;
    private String certificateFingerprint;

    @BeforeEach
    void setUp() throws Exception {
        jdbc.update("DELETE FROM device_outbox_replay_operation");
        jdbc.update("DELETE FROM device_offline_policy");
        jdbc.update("DELETE FROM device_command_delivery");
        jdbc.update("DELETE FROM device_command");
        jdbc.update("DELETE FROM device_command_sequence");
        jdbc.update("DELETE FROM device_online_debit_intent");
        jdbc.update("DELETE FROM device_message_identity");
        jdbc.update("DELETE FROM device_message_sequence");
        jdbc.update("DELETE FROM device_activation_proof");
        jdbc.update("DELETE FROM device_outbox");
        jdbc.update("DELETE FROM device_shadow_report");
        jdbc.update("DELETE FROM device_shadow_operation");
        jdbc.update("DELETE FROM device_shadow");
        jdbc.update("DELETE FROM device_heartbeat");
        jdbc.update("DELETE FROM device_connection_state");
        jdbc.update("DELETE FROM device_inbox");
        jdbc.update("DELETE FROM device_event_sequence");
        jdbc.update("DELETE FROM device_nonce");
        jdbc.update("DELETE FROM device_certificate");
        jdbc.update("DELETE FROM device_audit_event");
        jdbc.update("DELETE FROM device_management_operation");
        jdbc.update("DELETE FROM device_registry");
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(256);
        keyPair = generator.generateKeyPair();
        certificate = new TestCertificate(keyPair.getPublic(), "protocol-certificate");
        certificateFingerprint = fingerprint(certificate.getEncoded());
        Instant now = Instant.parse("2026-11-27T00:00:00Z");
        jdbc.update("INSERT INTO device_registry (tenant_id, terminal_id, device_type, protocol, "
                        + "certificate_fingerprint, certificate_serial_number, certificate_not_after, status, "
                        + "create_time, update_time) VALUES (?, ?, 'CONSUMPTION', 'HTTP_JSON', ?, '01A4F0', ?, "
                        + "'ACTIVE', ?, ?)", TENANT_ID, TERMINAL_ID, certificateFingerprint,
                java.sql.Timestamp.from(Instant.parse("2030-11-27T00:00:00Z")),
                java.sql.Timestamp.from(now), java.sql.Timestamp.from(now));
        jdbc.update("INSERT INTO device_certificate (certificate_fingerprint, tenant_id, terminal_id, "
                        + "certificate_serial_number, certificate_not_after, lifecycle_status, create_time, update_time) "
                        + "VALUES (?, ?, ?, '01A4F0', ?, 'CURRENT', ?, ?)", certificateFingerprint, TENANT_ID,
                TERMINAL_ID, java.sql.Timestamp.from(Instant.parse("2030-11-27T00:00:00Z")),
                java.sql.Timestamp.from(now), java.sql.Timestamp.from(now));
    }

    @Test
    void runtimeApiDocumentationIncludesReservationReconciliationContract() throws Exception {
        String documentation = mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(documentation).contains(
                "/api/device/v1/tenants/{tenantId}/devices/{terminalId}/reconciliations/reservations",
                "确认终端流水收敛并释放过期预留",
                "永久预留和待复核预留不会释放");
    }

    @Test
    void rejectsOversizedEventBeforeParsingItsJsonBody() throws Exception {
        byte[] body = new byte[256 * 1024 + 1];

        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Device-Nonce", nonce("oversized-event"))
                        .header("X-Device-Signature", "0".repeat(64))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"));
    }

    @Test
    void acceptsTheSignedReservationReconciliationProtocolRoute() throws Exception {
        String path = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID
                + "/reconciliations/reservations";
        UUID requestId = messageId("reservation-reconciliation");
        String body = "{\"cardId\":\"22222222-2222-4222-8222-222222222222\","
                + "\"reservationId\":\"44444444-4444-4444-8444-444444444444\","
                + "\"messageId\":\"" + requestId + "\",\"localSeqNo\":1}";
        String requestNonce = nonce("reservation-reconciliation");

        mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Device-Nonce", requestNonce)
                        .header("X-Device-Signature", sign(path, body, requestNonce, requestId, 1))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("OFFLINE_RESERVATION_UNAVAILABLE"));
    }

    @Test
    void acceptsAndDeduplicatesSignedDeviceEvents() throws Exception {
        String body = eventBody(1, "message-1");
        String nonce = nonce("nonce-1");
        UUID messageId = messageId("message-1");
        String signature = sign(body, nonce, messageId, 1);

        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Device-Nonce", nonce).header("X-Device-Signature", signature)
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.receiptStatus").value("ACCEPTED"))
                .andExpect(jsonPath("$.data.nextExpectedLocalSeqNo").value(2));
        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Device-Nonce", nonce("nonce-1-retry"))
                        .header("X-Device-Signature", sign(body, nonce("nonce-1-retry"), messageId, 1))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.receiptStatus").value("DUPLICATE"));
        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Device-Nonce", nonce)
                        .header("X-Device-Signature", signature)
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_REPLAY_DETECTED"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_outbox WHERE tenant_id = ? AND terminal_id = ?",
                Integer.class, TENANT_ID, TERMINAL_ID)).isEqualTo(1);
    }

    @Test
    void activatesRegisteredDeviceWithCurrentCertificateProofAndReplaySafeRetry() throws Exception {
        jdbc.update("UPDATE device_registry SET status = 'REGISTERED' WHERE tenant_id = ? AND terminal_id = ?",
                TENANT_ID, TERMINAL_ID);
        String activationPath = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID + "/activation";
        String body = activationBody("activation-proof-1", 1);
        String firstNonce = nonce("activation-first");

        mockMvc.perform(post(activationPath).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Device-Nonce", firstNonce)
                        .header("X-Device-Signature", sign(activationPath, body, firstNonce,
                                messageId("activation-proof-1"), 1))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.messageId").value(messageId("activation-proof-1").toString()))
                .andExpect(jsonPath("$.data.localSeqNo").value(1));

        String differentProofBody = activationBody("activation-proof-different", 2);
        String differentProofNonce = nonce("activation-different-proof");
        mockMvc.perform(post(activationPath).contentType(MediaType.APPLICATION_JSON).content(differentProofBody)
                        .header("X-Device-Nonce", differentProofNonce)
                        .header("X-Device-Signature", sign(activationPath, differentProofBody, differentProofNonce,
                                messageId("activation-proof-different"), 2))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_STATE_CONFLICT"));

        String retryNonce = nonce("activation-retry");
        mockMvc.perform(post(activationPath).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Device-Nonce", retryNonce)
                        .header("X-Device-Signature", sign(activationPath, body, retryNonce,
                                messageId("activation-proof-1"), 1))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        mockMvc.perform(post(activationPath).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Device-Nonce", retryNonce)
                        .header("X-Device-Signature", sign(activationPath, body, retryNonce,
                                messageId("activation-proof-1"), 1))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_REPLAY_DETECTED"));

        assertThat(jdbc.queryForObject("SELECT status FROM device_registry WHERE tenant_id = ? AND terminal_id = ?",
                String.class, TENANT_ID, TERMINAL_ID)).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_audit_event "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND action = 'DEVICE_ACTIVATED'",
                Integer.class, TENANT_ID, TERMINAL_ID)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_activation_proof "
                        + "WHERE tenant_id = ? AND terminal_id = ?", Integer.class, TENANT_ID, TERMINAL_ID))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT next_expected_local_seq_no FROM device_event_sequence "
                        + "WHERE tenant_id = ? AND terminal_id = ?", Long.class, TENANT_ID, TERMINAL_ID))
                .isEqualTo(2);

        String reusedSequenceEvent = eventBody(1, "event-reusing-activation-sequence");
        String eventNonce = nonce("activation-sequence-reuse");
        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(reusedSequenceEvent)
                        .header("X-Device-Nonce", eventNonce)
                        .header("X-Device-Signature", sign(reusedSequenceEvent, eventNonce,
                                messageId("event-reusing-activation-sequence"), 1))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_EVENT_CONFLICT"));
    }

    @Test
    void rejectsActivationProofSignedForAnotherPathOrPresentedWithAnotherCertificate() throws Exception {
        jdbc.update("UPDATE device_registry SET status = 'REGISTERED' WHERE tenant_id = ? AND terminal_id = ?",
                TENANT_ID, TERMINAL_ID);
        String activationPath = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID + "/activation";
        String body = activationBody("activation-proof-invalid", 1);
        String wrongPathNonce = nonce("activation-wrong-path");
        mockMvc.perform(post(activationPath).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Device-Nonce", wrongPathNonce)
                        .header("X-Device-Signature", sign(PATH, body, wrongPathNonce,
                                messageId("activation-proof-invalid"), 1))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("DEVICE_AUTHENTICATION_FAILED"));

        X509Certificate otherCertificate = new TestCertificate(keyPair.getPublic(), "other-certificate");
        String validNonce = nonce("activation-wrong-certificate");
        mockMvc.perform(post(activationPath).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Device-Nonce", validNonce)
                        .header("X-Device-Signature", sign(activationPath, body, validNonce,
                                messageId("activation-proof-invalid"), 1))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{otherCertificate}))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("DEVICE_AUTHENTICATION_FAILED"));

        assertThat(jdbc.queryForObject("SELECT status FROM device_registry WHERE tenant_id = ? AND terminal_id = ?",
                String.class, TENANT_ID, TERMINAL_ID)).isEqualTo("REGISTERED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_audit_event "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND action = 'DEVICE_ACTIVATED'",
                Integer.class, TENANT_ID, TERMINAL_ID)).isZero();
    }

    @Test
    void rejectsActivationProofThatWouldSkipTheNextExpectedMessageSequence() throws Exception {
        jdbc.update("UPDATE device_registry SET status = 'REGISTERED' WHERE tenant_id = ? AND terminal_id = ?",
                TENANT_ID, TERMINAL_ID);
        String activationPath = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID + "/activation";
        String body = activationBody("activation-sequence-gap", 2);
        String activationNonce = nonce("activation-sequence-gap");

        mockMvc.perform(post(activationPath).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Device-Nonce", activationNonce)
                        .header("X-Device-Signature", sign(activationPath, body, activationNonce,
                                messageId("activation-sequence-gap"), 2))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_ACTIVATION_CONFLICT"));

        assertThat(jdbc.queryForObject("SELECT status FROM device_registry WHERE tenant_id = ? AND terminal_id = ?",
                String.class, TENANT_ID, TERMINAL_ID)).isEqualTo("REGISTERED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_activation_proof "
                        + "WHERE tenant_id = ? AND terminal_id = ?", Integer.class, TENANT_ID, TERMINAL_ID))
                .isZero();
    }

    @Test
    void concurrentActivationProofsCommitOneStateTransitionAndAudit() throws Exception {
        jdbc.update("UPDATE device_registry SET status = 'REGISTERED' WHERE tenant_id = ? AND terminal_id = ?",
                TENANT_ID, TERMINAL_ID);
        String activationPath = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID + "/activation";
        String firstBody = activationBody("activation-concurrent-1", 1);
        String secondBody = firstBody;
        UUID proofId = messageId("activation-concurrent-1");
        String firstNonce = nonce("activation-concurrent-first");
        String secondNonce = nonce("activation-concurrent-second");
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> first = executor.submit(() -> submitActivationWhenReleased(ready, start,
                    activationPath, firstBody, firstNonce, proofId, 1));
            Future<Integer> second = executor.submit(() -> submitActivationWhenReleased(ready, start,
                    activationPath, secondBody, secondNonce, proofId, 1));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 200);
        } finally {
            executor.shutdownNow();
        }

        assertThat(jdbc.queryForObject("SELECT status FROM device_registry WHERE tenant_id = ? AND terminal_id = ?",
                String.class, TENANT_ID, TERMINAL_ID)).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_audit_event "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND action = 'DEVICE_ACTIVATED'",
                Integer.class, TENANT_ID, TERMINAL_ID)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_activation_proof "
                        + "WHERE tenant_id = ? AND terminal_id = ?", Integer.class, TENANT_ID, TERMINAL_ID))
                .isEqualTo(1);
    }

    @Test
    void rollsBackActivationStateProofNonceAndSequenceWhenAuditWriteFails() throws Exception {
        jdbc.update("UPDATE device_registry SET status = 'REGISTERED' WHERE tenant_id = ? AND terminal_id = ?",
                TENANT_ID, TERMINAL_ID);
        jdbc.execute("ALTER TABLE device_audit_event ADD CONSTRAINT chk_activation_audit_failure "
                + "CHECK (action <> 'DEVICE_ACTIVATED')");
        String activationPath = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID + "/activation";
        String body = activationBody("activation-audit-failure", 1);
        String activationNonce = nonce("activation-audit-failure");
        UUID activationMessageId = messageId("activation-audit-failure");
        String activationSignature = sign(activationPath, body, activationNonce, activationMessageId, 1);
        try {
            assertThatThrownBy(() -> activationService.activate(TENANT_ID, TERMINAL_ID,
                    new DeviceActivationDTO(activationMessageId, 1), body.getBytes(StandardCharsets.UTF_8),
                    activationNonce, activationSignature, certificate))
                    .isInstanceOf(RuntimeException.class);
        } finally {
            jdbc.execute("ALTER TABLE device_audit_event DROP CONSTRAINT chk_activation_audit_failure");
        }

        assertThat(jdbc.queryForObject("SELECT status FROM device_registry WHERE tenant_id = ? AND terminal_id = ?",
                String.class, TENANT_ID, TERMINAL_ID)).isEqualTo("REGISTERED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_activation_proof "
                        + "WHERE tenant_id = ? AND terminal_id = ?", Integer.class, TENANT_ID, TERMINAL_ID))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_message_sequence "
                        + "WHERE tenant_id = ? AND terminal_id = ?", Integer.class, TENANT_ID, TERMINAL_ID))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_nonce "
                        + "WHERE tenant_id = ? AND terminal_id = ?", Integer.class, TENANT_ID, TERMINAL_ID))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_event_sequence "
                        + "WHERE tenant_id = ? AND terminal_id = ?", Integer.class, TENANT_ID, TERMINAL_ID))
                .isZero();
    }

    @Test
    void preservesSequenceGapAndRejectsMessageOrCertificateConflicts() throws Exception {
        String gapBody = eventBody(3, "message-3");
        String gapNonce = nonce("nonce-gap");
        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(gapBody)
                        .header("X-Device-Nonce", gapNonce).header("X-Device-Signature",
                                sign(gapBody, gapNonce, messageId("message-3"), 3))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.nextExpectedLocalSeqNo").value(1));

        String conflictingBody = eventBody(3, "message-3-other");
        String conflictingNonce = nonce("nonce-conflict");
        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(conflictingBody)
                        .header("X-Device-Nonce", conflictingNonce).header("X-Device-Signature",
                                sign(conflictingBody, conflictingNonce, messageId("message-3-other"), 3))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_EVENT_CONFLICT"));

        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(gapBody)
                        .header("X-Device-Nonce", nonce("nonce-no-cert"))
                        .header("X-Device-Signature", sign(gapBody, nonce("nonce-no-cert"), messageId("message-3"), 3)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("DEVICE_AUTHENTICATION_FAILED"));
    }

    @Test
    void acceptsSignedHeartbeatsAndIgnoresOutOfOrderStateRegression() throws Exception {
        String heartbeatPath = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID + "/heartbeat";
        String firstBody = heartbeatBody(1, "heartbeat-1", "firmware-1");
        String firstNonce = nonce("heartbeat-first");
        UUID firstId = messageId("heartbeat-1");
        mockMvc.perform(post(heartbeatPath).contentType(MediaType.APPLICATION_JSON).content(firstBody)
                        .header("X-Device-Nonce", firstNonce)
                        .header("X-Device-Signature", sign(heartbeatPath, firstBody, firstNonce, firstId, 1))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.receiptStatus").value("ACCEPTED"))
                .andExpect(jsonPath("$.data.connectionStatus").value("ONLINE"))
                .andExpect(jsonPath("$.data.lastLocalSeqNo").value(1));

        String retryNonce = nonce("heartbeat-retry");
        mockMvc.perform(post(heartbeatPath).contentType(MediaType.APPLICATION_JSON).content(firstBody)
                        .header("X-Device-Nonce", retryNonce)
                        .header("X-Device-Signature", sign(heartbeatPath, firstBody, retryNonce, firstId, 1))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.receiptStatus").value("DUPLICATE"));

        String newestBody = heartbeatBody(3, "heartbeat-3", "firmware-3");
        String newestNonce = nonce("heartbeat-newest");
        mockMvc.perform(post(heartbeatPath).contentType(MediaType.APPLICATION_JSON).content(newestBody)
                        .header("X-Device-Nonce", newestNonce)
                        .header("X-Device-Signature", sign(heartbeatPath, newestBody, newestNonce,
                                messageId("heartbeat-3"), 3))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.lastLocalSeqNo").value(3));

        String staleBody = heartbeatBody(2, "heartbeat-2", "firmware-2");
        String staleNonce = nonce("heartbeat-stale");
        mockMvc.perform(post(heartbeatPath).contentType(MediaType.APPLICATION_JSON).content(staleBody)
                        .header("X-Device-Nonce", staleNonce)
                        .header("X-Device-Signature", sign(heartbeatPath, staleBody, staleNonce,
                                messageId("heartbeat-2"), 2))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.receiptStatus").value("STALE"))
                .andExpect(jsonPath("$.data.lastLocalSeqNo").value(3));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_heartbeat WHERE tenant_id = ? AND terminal_id = ?",
                Integer.class, TENANT_ID, TERMINAL_ID)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT firmware_version FROM device_connection_state "
                + "WHERE tenant_id = ? AND terminal_id = ?", String.class, TENANT_ID, TERMINAL_ID))
                .isEqualTo("firmware-3");
        assertThat(jdbc.queryForObject("SELECT next_expected_local_seq_no FROM device_event_sequence "
                + "WHERE tenant_id = ? AND terminal_id = ?", Long.class, TENANT_ID, TERMINAL_ID)).isEqualTo(4L);
    }

    @Test
    void rejectsLocalSequenceReuseAcrossEventHeartbeatAndShadowMessages() throws Exception {
        String eventBody = eventBody(8, "shared-sequence-event");
        String eventNonce = nonce("shared-sequence-event");
        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(eventBody)
                        .header("X-Device-Nonce", eventNonce)
                        .header("X-Device-Signature", sign(eventBody, eventNonce,
                                messageId("shared-sequence-event"), 8))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isAccepted());

        String heartbeatPath = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID + "/heartbeat";
        String heartbeatBody = heartbeatBody(8, "shared-sequence-heartbeat", "firmware-1");
        String heartbeatNonce = nonce("shared-sequence-heartbeat");
        mockMvc.perform(post(heartbeatPath).contentType(MediaType.APPLICATION_JSON).content(heartbeatBody)
                        .header("X-Device-Nonce", heartbeatNonce)
                        .header("X-Device-Signature", sign(heartbeatPath, heartbeatBody, heartbeatNonce,
                                messageId("shared-sequence-heartbeat"), 8))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_HEARTBEAT_CONFLICT"));

        initializeDesiredShadow();
        String reportPath = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID
                + "/shadow/reports";
        String reportBody = shadowReportBody(8, "shared-sequence-shadow");
        String reportNonce = nonce("shared-sequence-shadow");
        mockMvc.perform(post(reportPath).contentType(MediaType.APPLICATION_JSON).content(reportBody)
                        .header("X-Device-Nonce", reportNonce)
                        .header("X-Device-Signature", sign(reportPath, reportBody, reportNonce,
                                messageId("shared-sequence-shadow"), 8))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_SHADOW_CONFLICT"));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_inbox WHERE local_seq_no = 8", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_heartbeat WHERE local_seq_no = 8", Integer.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_shadow_report WHERE local_seq_no = 8",
                Integer.class)).isZero();
    }

    @Test
    void reservesSequencesFromHeartbeatAndShadowReportsForLaterEvents() throws Exception {
        String heartbeatPath = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID + "/heartbeat";
        String heartbeatBody = heartbeatBody(1, "heartbeat-sequence-source", "firmware-1");
        String heartbeatNonce = nonce("heartbeat-sequence-source");
        mockMvc.perform(post(heartbeatPath).contentType(MediaType.APPLICATION_JSON).content(heartbeatBody)
                        .header("X-Device-Nonce", heartbeatNonce)
                        .header("X-Device-Signature", sign(heartbeatPath, heartbeatBody, heartbeatNonce,
                                messageId("heartbeat-sequence-source"), 1))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isAccepted());

        initializeDesiredShadow();
        String reportPath = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID
                + "/shadow/reports";
        String reportBody = shadowReportBody(2, "shadow-sequence-source");
        String reportNonce = nonce("shadow-sequence-source");
        mockMvc.perform(post(reportPath).contentType(MediaType.APPLICATION_JSON).content(reportBody)
                        .header("X-Device-Nonce", reportNonce)
                        .header("X-Device-Signature", sign(reportPath, reportBody, reportNonce,
                                messageId("shadow-sequence-source"), 2))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isAccepted());

        String eventBody = eventBody(2, "event-after-shadow");
        String eventNonce = nonce("event-after-shadow");
        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(eventBody)
                        .header("X-Device-Nonce", eventNonce)
                        .header("X-Device-Signature", sign(eventBody, eventNonce, messageId("event-after-shadow"), 2))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_EVENT_CONFLICT"));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_inbox", Integer.class)).isZero();

        String nextEventBody = eventBody(3, "event-after-shadow-sequence");
        String nextEventNonce = nonce("event-after-shadow-sequence");
        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(nextEventBody)
                        .header("X-Device-Nonce", nextEventNonce)
                        .header("X-Device-Signature", sign(nextEventBody, nextEventNonce,
                                messageId("event-after-shadow-sequence"), 3))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.nextExpectedLocalSeqNo").value(4));
    }

    @Test
    void rejectsMessageIdReuseAcrossHeartbeatAndShadowReport() throws Exception {
        UUID sharedMessageId = messageId("shared-transport-message-id");
        String heartbeatPath = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID + "/heartbeat";
        String heartbeatBody = "{\"messageId\":\"" + sharedMessageId + "\",\"schemaVersion\":1,"
                + "\"localSeqNo\":1,\"protocolVersion\":\"HTTP_JSON_V1\",\"firmwareVersion\":\"firmware-1\"}";
        String heartbeatNonce = nonce("shared-message-id-heartbeat");
        mockMvc.perform(post(heartbeatPath).contentType(MediaType.APPLICATION_JSON).content(heartbeatBody)
                        .header("X-Device-Nonce", heartbeatNonce)
                        .header("X-Device-Signature", sign(heartbeatPath, heartbeatBody, heartbeatNonce,
                                sharedMessageId, 1))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isAccepted());

        initializeDesiredShadow();
        String reportPath = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID
                + "/shadow/reports";
        String reportBody = "{\"messageId\":\"" + sharedMessageId + "\",\"schemaVersion\":1,"
                + "\"localSeqNo\":2,\"reportedVersion\":1,\"reportedState\":{\"clockSynchronized\":true}}";
        String reportNonce = nonce("shared-message-id-shadow");
        mockMvc.perform(post(reportPath).contentType(MediaType.APPLICATION_JSON).content(reportBody)
                        .header("X-Device-Nonce", reportNonce)
                        .header("X-Device-Signature", sign(reportPath, reportBody, reportNonce, sharedMessageId, 2))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_SHADOW_CONFLICT"));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_shadow_report", Integer.class)).isZero();
    }

    @Test
    void concurrentEventAndHeartbeatClaimsForOneSequenceCommitOnlyOneMessage() throws Exception {
        String eventBody = eventBody(20, "concurrent-sequence-event");
        String eventNonce = nonce("concurrent-sequence-event");
        String eventSignature = sign(eventBody, eventNonce, messageId("concurrent-sequence-event"), 20);
        String heartbeatPath = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID + "/heartbeat";
        String heartbeatBody = heartbeatBody(20, "concurrent-sequence-heartbeat", "firmware-1");
        String heartbeatNonce = nonce("concurrent-sequence-heartbeat");
        String heartbeatSignature = sign(heartbeatPath, heartbeatBody, heartbeatNonce,
                messageId("concurrent-sequence-heartbeat"), 20);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Integer> eventStatus = executor.submit(() -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Start signal timed out");
                return mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(eventBody)
                                .header("X-Device-Nonce", eventNonce).header("X-Device-Signature", eventSignature)
                                .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                        .andReturn().getResponse().getStatus();
            });
            Future<Integer> heartbeatStatus = executor.submit(() -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Start signal timed out");
                return mockMvc.perform(post(heartbeatPath).contentType(MediaType.APPLICATION_JSON).content(heartbeatBody)
                                .header("X-Device-Nonce", heartbeatNonce)
                                .header("X-Device-Signature", heartbeatSignature)
                                .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                        .andReturn().getResponse().getStatus();
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            assertThat(List.of(eventStatus.get(10, TimeUnit.SECONDS), heartbeatStatus.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(202, 409);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_message_sequence "
                    + "WHERE tenant_id = ? AND terminal_id = ? AND local_seq_no = 20", Integer.class,
                    TENANT_ID, TERMINAL_ID)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_inbox", Integer.class)
                    + jdbc.queryForObject("SELECT COUNT(*) FROM device_heartbeat", Integer.class)).isEqualTo(1);
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void rejectsHeartbeatWithoutMutualTlsCertificate() throws Exception {
        String heartbeatPath = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID + "/heartbeat";
        String body = heartbeatBody(1, "heartbeat-without-cert", "firmware-1");
        String nonce = nonce("heartbeat-no-cert");

        mockMvc.perform(post(heartbeatPath).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Device-Nonce", nonce)
                        .header("X-Device-Signature", sign(heartbeatPath, body, nonce,
                                messageId("heartbeat-without-cert"), 1))
                        .header("X-Forwarded-Client-Cert", "Hash=attacker-controlled")
                        .header("X-SSL-Client-Cert", "attacker-controlled")
                        .header("X-Gateway-Assertion", "attacker-controlled"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("DEVICE_AUTHENTICATION_FAILED"));
    }

    @Test
    void acceptsAndDeduplicatesSignedShadowReports() throws Exception {
        String reportPath = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID
                + "/shadow/reports";
        String desiredState = "{\"clockSynchronized\":true}";
        jdbc.update("INSERT INTO device_shadow (tenant_id, terminal_id, desired_version, desired_state_json, "
                        + "desired_digest, desired_updated_at, reported_version, reported_state_json, reported_digest, "
                        + "create_time, update_time) VALUES (?, ?, 1, ?, ?, CURRENT_TIMESTAMP(6), 0, '{}', ?, "
                        + "CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))",
                TENANT_ID, TERMINAL_ID, desiredState, fingerprint(desiredState.getBytes(StandardCharsets.UTF_8)),
                fingerprint("{}".getBytes(StandardCharsets.UTF_8)));
        String body = "{\"messageId\":\"" + messageId("shadow-report-1")
                + "\",\"schemaVersion\":1,\"localSeqNo\":4,\"reportedVersion\":1,"
                + "\"reportedState\":{\"clockSynchronized\":true}}";
        String firstNonce = nonce("shadow-report-first");
        mockMvc.perform(post(reportPath).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Device-Nonce", firstNonce)
                        .header("X-Device-Signature", sign(reportPath, body, firstNonce,
                                messageId("shadow-report-1"), 4))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.receiptStatus").value("ACCEPTED"))
                .andExpect(jsonPath("$.data.reportedVersion").value(1));

        String retryNonce = nonce("shadow-report-retry");
        mockMvc.perform(post(reportPath).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Device-Nonce", retryNonce)
                        .header("X-Device-Signature", sign(reportPath, body, retryNonce,
                                messageId("shadow-report-1"), 4))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.receiptStatus").value("DUPLICATE"));

        assertThat(jdbc.queryForObject("SELECT reported_version FROM device_shadow WHERE tenant_id = ? "
                + "AND terminal_id = ?", Long.class, TENANT_ID, TERMINAL_ID)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_shadow_report WHERE tenant_id = ? "
                + "AND terminal_id = ?", Integer.class, TENANT_ID, TERMINAL_ID)).isEqualTo(1);
    }

    @Test
    void acceptsTheReplacedCertificateOnlyUntilItsOverlapDeadline() throws Exception {
        Instant now = Instant.now();
        String currentFingerprint = "f".repeat(64);
        jdbc.update("UPDATE device_registry SET certificate_fingerprint = ?, certificate_serial_number = ? "
                        + "WHERE tenant_id = ? AND terminal_id = ?",
                currentFingerprint, "02B5A1", TENANT_ID, TERMINAL_ID);
        jdbc.update("UPDATE device_certificate SET lifecycle_status = 'REPLACED', overlap_until = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND certificate_fingerprint = ?",
                java.sql.Timestamp.from(now.plusSeconds(60)), java.sql.Timestamp.from(now),
                TENANT_ID, TERMINAL_ID, certificateFingerprint);
        jdbc.update("INSERT INTO device_certificate (certificate_fingerprint, tenant_id, terminal_id, "
                        + "certificate_serial_number, certificate_not_after, lifecycle_status, create_time, update_time) "
                        + "VALUES (?, ?, ?, '02B5A1', ?, 'CURRENT', ?, ?)",
                currentFingerprint, TENANT_ID, TERMINAL_ID,
                java.sql.Timestamp.from(Instant.parse("2031-11-27T00:00:00Z")),
                java.sql.Timestamp.from(now), java.sql.Timestamp.from(now));

        String firstBody = eventBody(1, "overlap-event-1");
        String firstNonce = nonce("overlap-valid");
        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(firstBody)
                        .header("X-Device-Nonce", firstNonce)
                        .header("X-Device-Signature", sign(firstBody, firstNonce, messageId("overlap-event-1"), 1))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isAccepted());

        jdbc.update("UPDATE device_certificate SET overlap_until = ?, update_time = ? "
                        + "WHERE certificate_fingerprint = ?",
                java.sql.Timestamp.from(Instant.now().minusSeconds(1)), java.sql.Timestamp.from(Instant.now()),
                certificateFingerprint);
        String expiredBody = eventBody(2, "overlap-event-2");
        String expiredNonce = nonce("overlap-expired");
        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(expiredBody)
                        .header("X-Device-Nonce", expiredNonce)
                        .header("X-Device-Signature", sign(expiredBody, expiredNonce,
                                messageId("overlap-event-2"), 2))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("DEVICE_AUTHENTICATION_FAILED"));
    }

    @Test
    void readsCommandsWithoutChangingDeliveryState() throws Exception {
        UUID commandId = messageId("command-read-only-poll");
        Instant expiresAt = Instant.now().plusSeconds(300);
        jdbc.update("INSERT INTO device_command_sequence (tenant_id, terminal_id, next_command_version, create_time, update_time) "
                        + "VALUES (?, ?, 2, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))", TENANT_ID, TERMINAL_ID);
        jdbc.update("INSERT INTO device_command (tenant_id, terminal_id, command_id, idempotency_key, command_type, "
                        + "command_version, expires_at, payload_digest, payload_json, status, created_by, request_digest, "
                        + "create_time, update_time) VALUES (?, ?, ?, 'read-only-command-1', 'SYNC_CLOCK', 1, ?, ?, '{}', "
                        + "'PENDING', 'provisioner', ?, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))", TENANT_ID,
                TERMINAL_ID, commandId.toString(), java.sql.Timestamp.from(expiresAt), "a".repeat(64), "b".repeat(64));

        String pollPath = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID
                + "/commands?afterVersion=0&limit=10";
        String firstNonce = nonce("command-read-only-first");
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(pollPath)
                        .header("X-Device-Nonce", firstNonce)
                        .header("X-Device-Signature", sign("GET", pollPath, "", firstNonce,
                                messageId("command-read-only-first"), 10))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.commands[0].commandId").value(commandId.toString()));

        String secondNonce = nonce("command-read-only-second");
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(pollPath)
                        .header("X-Device-Nonce", secondNonce)
                        .header("X-Device-Signature", sign("GET", pollPath, "", secondNonce,
                                messageId("command-read-only-second"), 11))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.commands[0].commandId").value(commandId.toString()));

        assertThat(jdbc.queryForObject("SELECT status FROM device_command WHERE command_id = ?", String.class,
                commandId.toString())).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_command_delivery WHERE command_id = ?",
                Integer.class, commandId.toString())).isZero();
    }

    @Test
    void claimsRetriesAndAcknowledgesSignedDeviceCommandsIdempotently() throws Exception {
        UUID commandId = messageId("command-poll-1");
        Instant expiresAt = Instant.now().plusSeconds(300);
        jdbc.update("INSERT INTO device_command_sequence (tenant_id, terminal_id, next_command_version, create_time, update_time) "
                        + "VALUES (?, ?, 2, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))", TENANT_ID, TERMINAL_ID);
        jdbc.update("INSERT INTO device_command (tenant_id, terminal_id, command_id, idempotency_key, command_type, "
                        + "command_version, expires_at, payload_digest, payload_json, status, created_by, request_digest, "
                        + "create_time, update_time) VALUES (?, ?, ?, 'poll-command-1', 'SYNC_CLOCK', 1, ?, ?, ?, 'PENDING', "
                        + "'provisioner', ?, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))", TENANT_ID, TERMINAL_ID,
                commandId.toString(), java.sql.Timestamp.from(expiresAt), "a".repeat(64), "{\"epoch\":1}", "b".repeat(64));

        String pollPath = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID + "/commands/poll";
        String pollBody = "{\"afterVersion\":0,\"limit\":10}";
        String pollNonce = nonce("command-poll-nonce");
        mockMvc.perform(post(pollPath).contentType(MediaType.APPLICATION_JSON).content(pollBody)
                        .header("X-Device-Nonce", pollNonce)
                        .header("X-Device-Signature", sign("POST", pollPath, pollBody, pollNonce,
                                messageId("poll-message"), 10))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.commands[0].commandId").value(commandId.toString()))
                .andExpect(jsonPath("$.data.commands[0].commandVersion").value(1))
                .andExpect(jsonPath("$.data.nextCommandVersion").value(1))
                .andExpect(jsonPath("$.data.hasMore").value(false));
        assertThat(jdbc.queryForObject("SELECT status FROM device_command WHERE command_id = ?", String.class,
                commandId.toString())).isEqualTo("AWAITING_ACK");

        String pollLeaseNonce = nonce("command-poll-within-lease");
        mockMvc.perform(post(pollPath).contentType(MediaType.APPLICATION_JSON).content(pollBody)
                        .header("X-Device-Nonce", pollLeaseNonce)
                        .header("X-Device-Signature", sign("POST", pollPath, pollBody, pollLeaseNonce,
                                messageId("poll-message-within-lease"), 11))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.commands").isEmpty());

        Instant retryAt = Instant.now().minusSeconds(1);
        jdbc.update("UPDATE device_command SET delivery_lease_until = ? WHERE command_id = ?",
                java.sql.Timestamp.from(retryAt), commandId.toString());
        jdbc.update("UPDATE device_command_delivery SET lease_until = ? WHERE command_id = ? AND attempt_number = 1",
                java.sql.Timestamp.from(retryAt), commandId.toString());
        String retryPollBody = "{\"afterVersion\":1,\"limit\":10}";
        String recoveringNonce = nonce("command-poll-expired-lease-recovery");
        mockMvc.perform(post(pollPath).contentType(MediaType.APPLICATION_JSON).content(retryPollBody)
                        .header("X-Device-Nonce", recoveringNonce)
                        .header("X-Device-Signature", sign("POST", pollPath, retryPollBody, recoveringNonce,
                                messageId("poll-message-expired-lease-recovery"), 12))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.commands").isEmpty());

        Thread.sleep(1100);
        String retryPollNonce = nonce("command-poll-after-expired-lease");
        mockMvc.perform(post(pollPath).contentType(MediaType.APPLICATION_JSON).content(retryPollBody)
                        .header("X-Device-Nonce", retryPollNonce)
                        .header("X-Device-Signature", sign("POST", pollPath, retryPollBody, retryPollNonce,
                                messageId("poll-message-after-expired-lease"), 13))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.commands[0].commandId").value(commandId.toString()))
                .andExpect(jsonPath("$.data.nextCommandVersion").value(1));
        assertThat(jdbc.queryForObject("SELECT delivery_attempts FROM device_command WHERE command_id = ?",
                Integer.class, commandId.toString())).isEqualTo(2);

        String resultPayload = "{\"ok\":true}";
        String resultDigest = fingerprint(resultPayload.getBytes(StandardCharsets.UTF_8));
        String ackPath = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID
                + "/commands/" + commandId + "/acknowledgements";
        String ackBody = "{\"commandVersion\":1,\"result\":\"APPLIED\",\"resultDigest\":\""
                + resultDigest + "\",\"resultPayload\":" + resultPayload
                + ",\"deviceReportedAt\":\"2026-11-30T00:00:00Z\"}";
        String ackNonce = nonce("command-ack-nonce");
        mockMvc.perform(post(ackPath).contentType(MediaType.APPLICATION_JSON).content(ackBody)
                        .header("X-Device-Nonce", ackNonce)
                        .header("X-Device-Signature", sign(ackPath, ackBody, ackNonce, messageId("ack-message"), 11))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.commandId").value(commandId.toString()))
                .andExpect(jsonPath("$.data.status").value("ACKNOWLEDGED"));

        String retryNonce = nonce("command-ack-retry");
        mockMvc.perform(post(ackPath).contentType(MediaType.APPLICATION_JSON).content(ackBody)
                        .header("X-Device-Nonce", retryNonce)
                        .header("X-Device-Signature", sign(ackPath, ackBody, retryNonce, messageId("ack-retry"), 12))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACKNOWLEDGED"));

        assertThat(jdbc.queryForObject("SELECT status FROM device_command WHERE command_id = ?", String.class,
                commandId.toString())).isEqualTo("ACKNOWLEDGED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_command_delivery WHERE command_id = ?",
                Integer.class, commandId.toString())).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT delivery_status FROM device_command_delivery "
                        + "WHERE command_id = ? AND attempt_number = 1", String.class, commandId.toString()))
                .isEqualTo("RETRY_WAIT");
        assertThat(jdbc.queryForObject("SELECT response_digest FROM device_command_delivery "
                        + "WHERE command_id = ? AND attempt_number = 2", String.class, commandId.toString()))
                .isEqualTo(resultDigest);
    }

    @Test
    void deadLettersCommandAfterDeliveryLeaseExpiresAtAttemptLimit() throws Exception {
        UUID commandId = messageId("command-dead-letter-1");
        Instant now = Instant.now();
        Instant leaseUntil = now.minusSeconds(1);
        jdbc.update("INSERT INTO device_command_sequence (tenant_id, terminal_id, next_command_version, create_time, update_time) "
                        + "VALUES (?, ?, 2, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))", TENANT_ID, TERMINAL_ID);
        jdbc.update("INSERT INTO device_command (tenant_id, terminal_id, command_id, idempotency_key, command_type, "
                        + "command_version, expires_at, payload_digest, payload_json, status, created_by, request_digest, "
                        + "delivery_attempts, next_delivery_at, delivery_lease_until, create_time, update_time) "
                        + "VALUES (?, ?, ?, 'dead-letter-command-1', 'SYNC_CLOCK', 1, ?, ?, '{}', 'AWAITING_ACK', "
                        + "'provisioner', ?, 6, ?, ?, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))",
                TENANT_ID, TERMINAL_ID, commandId.toString(), java.sql.Timestamp.from(now.plusSeconds(300)),
                "a".repeat(64), "b".repeat(64), java.sql.Timestamp.from(now), java.sql.Timestamp.from(leaseUntil));
        jdbc.update("INSERT INTO device_command_delivery (tenant_id, terminal_id, command_id, attempt_number, "
                        + "delivery_status, lease_until, create_time, update_time) "
                        + "VALUES (?, ?, ?, 6, 'AWAITING_ACK', ?, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))",
                TENANT_ID, TERMINAL_ID, commandId.toString(), java.sql.Timestamp.from(leaseUntil));

        String pollPath = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID + "/commands/poll";
        String pollBody = "{\"afterVersion\":0,\"limit\":10}";
        String pollNonce = nonce("command-dead-letter-poll");
        mockMvc.perform(post(pollPath).contentType(MediaType.APPLICATION_JSON).content(pollBody)
                        .header("X-Device-Nonce", pollNonce)
                        .header("X-Device-Signature", sign("POST", pollPath, pollBody, pollNonce,
                                messageId("command-dead-letter-poll"), 20))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.commands").isEmpty());

        assertThat(jdbc.queryForObject("SELECT status FROM device_command WHERE command_id = ?", String.class,
                commandId.toString())).isEqualTo("DEAD_LETTERED");
        assertThat(jdbc.queryForObject("SELECT delivery_status FROM device_command_delivery WHERE command_id = ? "
                        + "AND attempt_number = 6", String.class, commandId.toString()))
                .isEqualTo("DEAD_LETTERED");
        assertThat(jdbc.queryForObject("SELECT failure_type FROM device_command_delivery WHERE command_id = ? "
                        + "AND attempt_number = 6", String.class, commandId.toString()))
                .isEqualTo("ACK_TIMEOUT");
    }

    @Test
    void concurrentClaimsCreateOnlyOneActiveDeliveryLease() throws Exception {
        UUID commandId = messageId("command-concurrent-claim");
        Instant expiresAt = Instant.now().plusSeconds(300);
        jdbc.update("INSERT INTO device_command_sequence (tenant_id, terminal_id, next_command_version, create_time, update_time) "
                        + "VALUES (?, ?, 2, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))", TENANT_ID, TERMINAL_ID);
        jdbc.update("INSERT INTO device_command (tenant_id, terminal_id, command_id, idempotency_key, command_type, "
                        + "command_version, expires_at, payload_digest, payload_json, status, created_by, request_digest, "
                        + "create_time, update_time) VALUES (?, ?, ?, 'concurrent-claim-1', 'SYNC_CLOCK', 1, ?, ?, '{}', "
                        + "'PENDING', 'provisioner', ?, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))", TENANT_ID,
                TERMINAL_ID, commandId.toString(), java.sql.Timestamp.from(expiresAt), "a".repeat(64), "b".repeat(64));

        String path = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID + "/commands/poll";
        String body = "{\"afterVersion\":0,\"limit\":10}";
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<String> first = executor.submit(() -> claimWhenReleased(ready, start, path, body,
                    "concurrent-claim-request-1", 20));
            Future<String> second = executor.submit(() -> claimWhenReleased(ready, start, path, body,
                    "concurrent-claim-request-2", 21));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            String firstBody = first.get(10, TimeUnit.SECONDS);
            String secondBody = second.get(10, TimeUnit.SECONDS);

            assertThat(firstBody).contains("\"code\":\"SUCCESS\"");
            assertThat(secondBody).contains("\"code\":\"SUCCESS\"");
            assertThat(firstBody.contains(commandId.toString())).isNotEqualTo(secondBody.contains(commandId.toString()));
            assertThat(jdbc.queryForObject("SELECT delivery_attempts FROM device_command WHERE command_id = ?",
                    Integer.class, commandId.toString())).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_command_delivery WHERE command_id = ?",
                    Integer.class, commandId.toString())).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void expiresOutstandingDeliveryAndRecordsCommandDeadline() throws Exception {
        UUID commandId = messageId("command-expired-delivery");
        Instant expiresAt = Instant.now().plusSeconds(300);
        jdbc.update("INSERT INTO device_command_sequence (tenant_id, terminal_id, next_command_version, create_time, update_time) "
                        + "VALUES (?, ?, 2, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))", TENANT_ID, TERMINAL_ID);
        jdbc.update("INSERT INTO device_command (tenant_id, terminal_id, command_id, idempotency_key, command_type, "
                        + "command_version, expires_at, payload_digest, payload_json, status, created_by, request_digest, "
                        + "create_time, update_time) VALUES (?, ?, ?, 'expired-delivery-1', 'SYNC_CLOCK', 1, ?, ?, '{}', "
                        + "'PENDING', 'provisioner', ?, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))", TENANT_ID,
                TERMINAL_ID, commandId.toString(), java.sql.Timestamp.from(expiresAt), "a".repeat(64), "b".repeat(64));

        String path = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID + "/commands/poll";
        String body = "{\"afterVersion\":0,\"limit\":10}";
        String claimNonce = nonce("expired-delivery-first-claim");
        mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Device-Nonce", claimNonce)
                        .header("X-Device-Signature", sign("POST", path, body, claimNonce,
                                messageId("expired-delivery-first-claim"), 30))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.commands[0].commandId").value(commandId.toString()));

        jdbc.update("UPDATE device_command SET expires_at = ? WHERE command_id = ?",
                java.sql.Timestamp.from(Instant.now().minusSeconds(1)), commandId.toString());
        String expireNonce = nonce("expired-delivery-poll");
        mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Device-Nonce", expireNonce)
                        .header("X-Device-Signature", sign("POST", path, body, expireNonce,
                                messageId("expired-delivery-poll"), 31))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.commands").isEmpty());

        assertThat(jdbc.queryForObject("SELECT status FROM device_command WHERE command_id = ?", String.class,
                commandId.toString())).isEqualTo("EXPIRED");
        assertThat(jdbc.queryForObject("SELECT delivery_status FROM device_command_delivery WHERE command_id = ? "
                        + "AND attempt_number = 1", String.class, commandId.toString()))
                .isEqualTo("EXPIRED");
        assertThat(jdbc.queryForObject("SELECT failure_type FROM device_command_delivery WHERE command_id = ? "
                        + "AND attempt_number = 1", String.class, commandId.toString()))
                .isEqualTo("COMMAND_EXPIRED");
    }

    @Test
    void replaysManualReviewOutboxOnceAndAuditsTheOperation() {
        UUID eventId = messageId("outbox-manual-review-replay");
        UUID outboxMessageId = messageId("outbox-manual-review-message");
        Instant now = Instant.now();
        jdbc.update("INSERT INTO device_outbox (event_id, tenant_id, terminal_id, message_id, local_seq_no, "
                        + "event_type, schema_version, payload_json, occurred_at, delivery_status, attempts, "
                        + "next_attempt_at, last_error, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, 42, 'CONSUMPTION', 1, '{}', ?, 'MANUAL_REVIEW', 20, ?, "
                        + "'IOException', ?, ?)",
                eventId.toString(), TENANT_ID, TERMINAL_ID, outboxMessageId.toString(),
                java.sql.Timestamp.from(now), java.sql.Timestamp.from(now),
                java.sql.Timestamp.from(now), java.sql.Timestamp.from(now));

        var first = outboxReplayService.replay(TENANT_ID, TERMINAL_ID, eventId, "outbox-replay-key-1",
                "device-provisioner");

        assertThat(first.accepted()).isTrue();
        assertThat(first.replay().status()).isEqualTo("PENDING");
        assertThat(first.replay().previousAttempts()).isEqualTo(20);
        assertThat(jdbc.queryForObject("SELECT delivery_status FROM device_outbox WHERE event_id = ?", String.class,
                eventId.toString())).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT attempts FROM device_outbox WHERE event_id = ?", Integer.class,
                eventId.toString())).isZero();

        var retry = outboxReplayService.replay(TENANT_ID, TERMINAL_ID, eventId, "outbox-replay-key-1",
                "device-provisioner");

        assertThat(retry.accepted()).isFalse();
        assertThat(retry.replay()).isEqualTo(first.replay());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_outbox_replay_operation WHERE event_id = ?",
                Integer.class, eventId.toString())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_audit_event "
                        + "WHERE action = 'DEVICE_OUTBOX_REPLAYED' AND terminal_id = ?", Integer.class, TERMINAL_ID))
                .isEqualTo(1);
    }

    @Test
    void persistsOutboxRetryAndMovesExhaustedPublishToManualReview() throws Exception {
        UUID eventId = messageId("outbox-broker-failure");
        Instant now = Instant.now();
        DeviceOutboxEvent event = new DeviceOutboxEvent(eventId, TENANT_ID, TERMINAL_ID,
                messageId("outbox-broker-failure-message"), 52, DeviceEventType.CONSUMPTION,
                1, "{\"amount\":\"1.00\"}", now);
        outboxMapper.insert(event, now);
        DefaultMQProducer producer = mock(DefaultMQProducer.class);
        doThrow(new IllegalStateException("broker offline")).when(producer).send(any(Message.class));
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        DeviceOutboxRelay relay = new DeviceOutboxRelay(outboxMapper, producer, "consumption-topic", "access-topic",
                "verification-topic", 10, 3, 2, 100, 250, meterRegistry);

        try {
            relay.publishPending();

            assertThat(jdbc.queryForObject("SELECT delivery_status FROM device_outbox WHERE event_id = ?",
                    String.class, eventId.toString())).isEqualTo("PENDING");
            assertThat(jdbc.queryForObject("SELECT attempts FROM device_outbox WHERE event_id = ?",
                    Integer.class, eventId.toString())).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT last_error FROM device_outbox WHERE event_id = ?",
                    String.class, eventId.toString())).isEqualTo("IllegalStateException");
            assertThat(jdbc.queryForObject("SELECT claimed_until FROM device_outbox WHERE event_id = ?",
                    java.sql.Timestamp.class, eventId.toString())).isNull();

            jdbc.update("UPDATE device_outbox SET next_attempt_at = ? WHERE event_id = ?",
                    java.sql.Timestamp.from(Instant.now().minusSeconds(1)), eventId.toString());
            relay.publishPending();

            assertThat(jdbc.queryForObject("SELECT delivery_status FROM device_outbox WHERE event_id = ?",
                    String.class, eventId.toString())).isEqualTo("MANUAL_REVIEW");
            assertThat(jdbc.queryForObject("SELECT attempts FROM device_outbox WHERE event_id = ?",
                    Integer.class, eventId.toString())).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT last_error FROM device_outbox WHERE event_id = ?",
                    String.class, eventId.toString())).isEqualTo("IllegalStateException");
        } finally {
            meterRegistry.close();
        }
    }

    private String claimWhenReleased(CountDownLatch ready, CountDownLatch start, String path, String body,
            String marker, long localSeqNo) throws Exception {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Command claims did not start");
        String requestNonce = nonce(marker);
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Device-Nonce", requestNonce)
                        .header("X-Device-Signature", sign("POST", path, body, requestNonce,
                                messageId(marker), localSeqNo))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andReturn().getResponse().getContentAsString();
    }

    private String eventBody(long localSeqNo, String marker) throws Exception {
        String payload = "{\"marker\":\"" + marker + "\"}";
        return "{\"messageId\":\"" + UUID.nameUUIDFromBytes(marker.getBytes(StandardCharsets.UTF_8))
                + "\",\"schemaVersion\":1,\"localSeqNo\":" + localSeqNo
                + ",\"payloadDigest\":\"" + fingerprint(payload.getBytes(StandardCharsets.UTF_8))
                + "\",\"issuedAt\":\"2026-11-27T02:00:00Z\",\"occurredAt\":\"2026-11-27T01:59:00Z\","
                + "\"eventType\":\"CONSUMPTION\",\"payload\":" + payload + "}";
    }

    private String heartbeatBody(long localSeqNo, String marker, String firmwareVersion) {
        return "{\"messageId\":\"" + messageId(marker) + "\",\"schemaVersion\":1,\"localSeqNo\":"
                + localSeqNo + ",\"protocolVersion\":\"HTTP_JSON_V1\",\"firmwareVersion\":\""
                + firmwareVersion + "\"}";
    }

    private String activationBody(String marker, long localSeqNo) {
        return "{\"messageId\":\"" + messageId(marker) + "\",\"localSeqNo\":" + localSeqNo + "}";
    }

    private int submitActivationWhenReleased(CountDownLatch ready, CountDownLatch start, String path,
            String body, String nonce, UUID messageId, long localSeqNo) throws Exception {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Activation requests did not start");
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Device-Nonce", nonce).header("X-Device-Signature",
                                sign(path, body, nonce, messageId, localSeqNo))
                        .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate}))
                .andReturn().getResponse().getStatus();
    }

    private void initializeDesiredShadow() throws Exception {
        String desiredState = "{\"clockSynchronized\":true}";
        jdbc.update("INSERT INTO device_shadow (tenant_id, terminal_id, desired_version, desired_state_json, "
                        + "desired_digest, desired_updated_at, reported_version, reported_state_json, reported_digest, "
                        + "create_time, update_time) VALUES (?, ?, 1, ?, ?, CURRENT_TIMESTAMP(6), 0, '{}', ?, "
                        + "CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))",
                TENANT_ID, TERMINAL_ID, desiredState, fingerprint(desiredState.getBytes(StandardCharsets.UTF_8)),
                fingerprint("{}".getBytes(StandardCharsets.UTF_8)));
    }

    private String shadowReportBody(long localSeqNo, String marker) {
        return "{\"messageId\":\"" + messageId(marker) + "\",\"schemaVersion\":1,\"localSeqNo\":"
                + localSeqNo + ",\"reportedVersion\":1,\"reportedState\":{\"clockSynchronized\":true}}";
    }

    private String sign(String body, String nonce, UUID messageId, long localSeqNo) throws Exception {
        return sign(PATH, body, nonce, messageId, localSeqNo);
    }

    private String sign(String path, String body, String nonce, UUID messageId, long localSeqNo) throws Exception {
        return sign("POST", path, body, nonce, messageId, localSeqNo);
    }

    private String sign(String method, String path, String body, String nonce, UUID messageId, long localSeqNo)
            throws Exception {
        String bodyDigest = fingerprint(body.getBytes(StandardCharsets.UTF_8));
        JWTClaimsSet claims = new JWTClaimsSet.Builder().claim("method", method).claim("path", path)
                .claim("tenantId", TENANT_ID).claim("terminalId", TERMINAL_ID)
                .claim("messageId", messageId.toString()).claim("localSeqNo", localSeqNo)
                .claim("issuedAt", Instant.now().toString()).claim("nonce", nonce).claim("bodyDigest", bodyDigest).build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).build(), claims);
        jwt.sign(new ECDSASigner(new ECKey.Builder(Curve.P_256, (java.security.interfaces.ECPublicKey) keyPair.getPublic())
                .privateKey((java.security.interfaces.ECPrivateKey) keyPair.getPrivate()).build()));
        return jwt.serialize();
    }

    private static String nonce(String value) {
        return java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString((value + "-0123456789abcdef").getBytes(StandardCharsets.UTF_8));
    }

    private static UUID messageId(String marker) {
        return UUID.nameUUIDFromBytes(marker.getBytes(StandardCharsets.UTF_8));
    }

    private static String fingerprint(byte[] bytes) throws Exception {
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static final class TestCertificate extends X509Certificate {
        private final PublicKey publicKey;
        private final byte[] encoded;

        private TestCertificate(PublicKey publicKey, String value) {
            this.publicKey = publicKey;
            this.encoded = value.getBytes(StandardCharsets.UTF_8);
        }

        @Override public byte[] getEncoded() { return encoded.clone(); }
        @Override public PublicKey getPublicKey() { return publicKey; }
        @Override public void checkValidity() { }
        @Override public void checkValidity(Date date) { }
        @Override public int getVersion() { return 3; }
        @Override public BigInteger getSerialNumber() { return BigInteger.ONE; }
        @Override public java.security.Principal getIssuerDN() { return () -> "CN=test"; }
        @Override public java.security.Principal getSubjectDN() { return () -> "CN=test"; }
        @Override public Date getNotBefore() { return Date.from(Instant.parse("2026-01-01T00:00:00Z")); }
        @Override public Date getNotAfter() { return Date.from(Instant.parse("2030-01-01T00:00:00Z")); }
        @Override public byte[] getTBSCertificate() { return encoded.clone(); }
        @Override public byte[] getSignature() { return new byte[0]; }
        @Override public String getSigAlgName() { return "SHA256withECDSA"; }
        @Override public String getSigAlgOID() { return "1.2.840.10045.4.3.2"; }
        @Override public byte[] getSigAlgParams() { return null; }
        @Override public boolean[] getIssuerUniqueID() { return null; }
        @Override public boolean[] getSubjectUniqueID() { return null; }
        @Override public boolean[] getKeyUsage() { return null; }
        @Override public int getBasicConstraints() { return -1; }
        @Override public void verify(PublicKey key) { }
        @Override public void verify(PublicKey key, String sigProvider) { }
        @Override public String toString() { return "test certificate"; }
        @Override public boolean hasUnsupportedCriticalExtension() { return false; }
        @Override public Set<String> getCriticalExtensionOIDs() { return null; }
        @Override public Set<String> getNonCriticalExtensionOIDs() { return null; }
        @Override public byte[] getExtensionValue(String oid) { return null; }
    }
}
