package com.onecard.device;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.onecard.device.api.dto.DeviceEventType;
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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "onecard.device.protocol.enabled=true",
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

    private KeyPair keyPair;
    private X509Certificate certificate;
    private String certificateFingerprint;

    @BeforeEach
    void setUp() throws Exception {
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
    }

    @Test
    void rejectsHeartbeatWithoutMutualTlsCertificate() throws Exception {
        String heartbeatPath = "/api/device/v1/tenants/" + TENANT_ID + "/devices/" + TERMINAL_ID + "/heartbeat";
        String body = heartbeatBody(1, "heartbeat-without-cert", "firmware-1");
        String nonce = nonce("heartbeat-no-cert");

        mockMvc.perform(post(heartbeatPath).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Device-Nonce", nonce)
                        .header("X-Device-Signature", sign(heartbeatPath, body, nonce,
                                messageId("heartbeat-without-cert"), 1)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("DEVICE_AUTHENTICATION_FAILED"));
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

    private String eventBody(long localSeqNo, String marker) {
        return "{\"messageId\":\"" + UUID.nameUUIDFromBytes(marker.getBytes(StandardCharsets.UTF_8))
                + "\",\"schemaVersion\":1,\"localSeqNo\":" + localSeqNo
                + ",\"payloadDigest\":\"" + "a".repeat(64)
                + "\",\"issuedAt\":\"2026-11-27T02:00:00Z\",\"occurredAt\":\"2026-11-27T01:59:00Z\","
                + "\"eventType\":\"CONSUMPTION\",\"payload\":{\"marker\":\"" + marker + "\"}}";
    }

    private String heartbeatBody(long localSeqNo, String marker, String firmwareVersion) {
        return "{\"messageId\":\"" + messageId(marker) + "\",\"schemaVersion\":1,\"localSeqNo\":"
                + localSeqNo + ",\"protocolVersion\":\"HTTP_JSON_V1\",\"firmwareVersion\":\""
                + firmwareVersion + "\"}";
    }

    private String sign(String body, String nonce, UUID messageId, long localSeqNo) throws Exception {
        return sign(PATH, body, nonce, messageId, localSeqNo);
    }

    private String sign(String path, String body, String nonce, UUID messageId, long localSeqNo) throws Exception {
        String bodyDigest = fingerprint(body.getBytes(StandardCharsets.UTF_8));
        JWTClaimsSet claims = new JWTClaimsSet.Builder().claim("method", "POST").claim("path", path)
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
