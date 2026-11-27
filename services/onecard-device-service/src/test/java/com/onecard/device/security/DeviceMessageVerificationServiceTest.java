package com.onecard.device.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeviceMessageVerificationServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-27T02:00:00Z");
    private static final String METHOD = "POST";
    private static final String PATH = "/api/device/v1/tenants/school-a/devices/terminal-01/events";
    private static final String BODY = "{\"messageId\":\"caa57c8c-757a-4ed4-8382-57a79af02854\","
            + "\"schemaVersion\":1,\"localSeqNo\":42,\"payloadDigest\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
            + "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\",\"issuedAt\":\"2026-11-27T02:00:00Z\","
            + "\"occurredAt\":\"2026-11-27T01:59:00Z\",\"eventType\":\"CONSUMPTION\","
            + "\"payload\":{\"businessEventId\":\"terminal-receipt-42\"}}";

    private ECPublicKey publicKey;
    private ECPrivateKey privateKey;
    private DeviceMessageVerificationService verifier;

    @BeforeEach
    void setUp() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(Curve.P_256.toECParameterSpec());
        KeyPair keyPair = generator.generateKeyPair();
        publicKey = (ECPublicKey) keyPair.getPublic();
        privateKey = (ECPrivateKey) keyPair.getPrivate();
        verifier = new DeviceMessageVerificationService(Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofSeconds(120));
    }

    @Test
    void acceptsValidEs256SignatureAndReturnsStableMessageIdentity() throws Exception {
        String nonce = nonce();
        String token = sign(nonce, NOW, BODY.getBytes(StandardCharsets.UTF_8), "terminal-01", publicKey);

        VerifiedDeviceMessage message = verifier.verify(METHOD, PATH, "school-a", "terminal-01",
                BODY.getBytes(StandardCharsets.UTF_8), nonce, token, publicKey);

        assertThat(message.messageId()).isEqualTo(UUID.fromString("caa57c8c-757a-4ed4-8382-57a79af02854"));
        assertThat(message.localSeqNo()).isEqualTo(42);
        assertThat(message.bodyDigest()).hasSize(64);
    }

    @Test
    void rejectsChangedMethodPathBodyOrTenant() throws Exception {
        String nonce = nonce();
        String token = sign(nonce, NOW, BODY.getBytes(StandardCharsets.UTF_8), "terminal-01", publicKey);

        assertThatThrownBy(() -> verifier.verify("PUT", PATH, "school-a", "terminal-01",
                BODY.getBytes(StandardCharsets.UTF_8), nonce, token, publicKey))
                .isInstanceOf(DeviceMessageVerificationException.class)
                .hasMessageContaining("method");
        assertThatThrownBy(() -> verifier.verify(METHOD, PATH + "/other", "school-a", "terminal-01",
                BODY.getBytes(StandardCharsets.UTF_8), nonce, token, publicKey))
                .isInstanceOf(DeviceMessageVerificationException.class)
                .hasMessageContaining("path");
        assertThatThrownBy(() -> verifier.verify(METHOD, PATH, "school-b", "terminal-01",
                BODY.getBytes(StandardCharsets.UTF_8), nonce, token, publicKey))
                .isInstanceOf(DeviceMessageVerificationException.class)
                .hasMessageContaining("tenant");
        assertThatThrownBy(() -> verifier.verify(METHOD, PATH, "school-a", "terminal-01",
                (BODY + " ").getBytes(StandardCharsets.UTF_8), nonce, token, publicKey))
                .isInstanceOf(DeviceMessageVerificationException.class)
                .hasMessageContaining("body");
    }

    @Test
    void rejectsWrongAlgorithmExpiredTimestampAndInvalidNonce() throws Exception {
        String nonce = nonce();
        String expired = sign(nonce, NOW.minusSeconds(121), BODY.getBytes(StandardCharsets.UTF_8), "terminal-01", publicKey);
        assertThatThrownBy(() -> verifier.verify(METHOD, PATH, "school-a", "terminal-01",
                BODY.getBytes(StandardCharsets.UTF_8), nonce, expired, publicKey))
                .isInstanceOf(DeviceMessageVerificationException.class)
                .hasMessageContaining("issuedAt");

        String invalidNonceToken = sign("short", NOW, BODY.getBytes(StandardCharsets.UTF_8), "terminal-01", publicKey);
        assertThatThrownBy(() -> verifier.verify(METHOD, PATH, "school-a", "terminal-01",
                BODY.getBytes(StandardCharsets.UTF_8), "short", invalidNonceToken, publicKey))
                .isInstanceOf(DeviceMessageVerificationException.class)
                .hasMessageContaining("nonce");

        String wrongAlgorithm = signWithAlgorithm(nonce, JWSAlgorithm.HS256);
        assertThatThrownBy(() -> verifier.verify(METHOD, PATH, "school-a", "terminal-01",
                BODY.getBytes(StandardCharsets.UTF_8), nonce, wrongAlgorithm, publicKey))
                .isInstanceOf(DeviceMessageVerificationException.class)
                .hasMessageContaining("algorithm");
    }

    private String sign(String nonce, Instant issuedAt, byte[] body, String terminalId, ECPublicKey ignored)
            throws Exception {
        return signWithAlgorithm(nonce, JWSAlgorithm.ES256, issuedAt, body, terminalId);
    }

    private String signWithAlgorithm(String nonce, JWSAlgorithm algorithm) throws Exception {
        return signWithAlgorithm(nonce, algorithm, NOW, BODY.getBytes(StandardCharsets.UTF_8), "terminal-01");
    }

    private String signWithAlgorithm(String nonce, JWSAlgorithm algorithm, Instant issuedAt, byte[] body,
            String terminalId) throws Exception {
        UUID messageId = UUID.fromString("caa57c8c-757a-4ed4-8382-57a79af02854");
        JWTClaimsSet claims = new JWTClaimsSet.Builder().claim("method", METHOD).claim("path", PATH)
                .claim("tenantId", "school-a").claim("terminalId", terminalId).claim("messageId", messageId.toString())
                .claim("localSeqNo", 42).claim("issuedAt", issuedAt.toString()).claim("nonce", nonce)
                .claim("bodyDigest", sha256(body)).build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(algorithm).build(), claims);
        if (!JWSAlgorithm.ES256.equals(algorithm)) {
            jwt.sign(new MACSigner("01234567890123456789012345678901".getBytes(StandardCharsets.UTF_8)));
            return jwt.serialize();
        }
        ECKey key = new ECKey.Builder(Curve.P_256, publicKey).privateKey(privateKey).build();
        jwt.sign(new ECDSASigner(key));
        return jwt.serialize();
    }

    private static String nonce() {
        return Base64.getUrlEncoder().withoutPadding().encodeToString("0123456789abcdef".getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(byte[] body) throws Exception {
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(body));
    }
}
