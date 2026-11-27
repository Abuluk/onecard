package com.onecard.device.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.interfaces.ECPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

public class DeviceMessageVerificationService {

    private final Clock clock;
    private final Duration clockSkew;

    public DeviceMessageVerificationService(Clock clock, Duration clockSkew) {
        this.clock = clock;
        this.clockSkew = clockSkew;
    }

    public VerifiedDeviceMessage verify(String method, String path, String tenantId, String terminalId,
            byte[] body, String nonce, String compactJws, ECPublicKey publicKey) {
        validateNonce(nonce);
        try {
            SignedJWT signedJwt = SignedJWT.parse(compactJws);
            if (!JWSAlgorithm.ES256.equals(signedJwt.getHeader().getAlgorithm())) {
                throw new DeviceMessageVerificationException("Unsupported signature algorithm");
            }
            ECKey verificationKey = new ECKey.Builder(signedJwt.getHeader().getJWK() == null
                    ? com.nimbusds.jose.jwk.Curve.P_256 : signedJwt.getHeader().getJWK().toECKey().getCurve(),
                    publicKey).build();
            if (!signedJwt.verify(new ECDSAVerifier(verificationKey))) {
                throw new DeviceMessageVerificationException("Device signature is invalid");
            }
            JWTClaimsSet claims = signedJwt.getJWTClaimsSet();
            expectClaim(claims.getStringClaim("method"), method, "method");
            expectClaim(claims.getStringClaim("path"), path, "path");
            expectClaim(claims.getStringClaim("tenantId"), tenantId, "tenant");
            expectClaim(claims.getStringClaim("terminalId"), terminalId, "terminal");
            expectClaim(claims.getStringClaim("nonce"), nonce, "nonce");
            Instant issuedAt = Instant.parse(claims.getStringClaim("issuedAt"));
            Instant now = clock.instant();
            if (issuedAt.isBefore(now.minus(clockSkew)) || issuedAt.isAfter(now.plus(clockSkew))) {
                throw new DeviceMessageVerificationException("issuedAt is outside the allowed clock window");
            }
            String bodyDigest = sha256(body);
            expectClaim(claims.getStringClaim("bodyDigest"), bodyDigest, "body");
            UUID messageId = UUID.fromString(claims.getStringClaim("messageId"));
            long localSeqNo = claims.getLongClaim("localSeqNo");
            if (localSeqNo < 1) throw new DeviceMessageVerificationException("localSeqNo must be positive");
            return new VerifiedDeviceMessage(messageId, localSeqNo, issuedAt, nonce, bodyDigest);
        } catch (DeviceMessageVerificationException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new DeviceMessageVerificationException("Device message verification failed");
        }
    }

    private static void validateNonce(String nonce) {
        try {
            if (nonce == null || Base64.getUrlDecoder().decode(nonce).length < 16) {
                throw new DeviceMessageVerificationException("nonce must contain at least 128 bits");
            }
        } catch (IllegalArgumentException exception) {
            throw new DeviceMessageVerificationException("nonce is not valid base64url");
        }
    }

    private static void expectClaim(String actual, String expected, String field) {
        if (actual == null || !MessageDigest.isEqual(actual.getBytes(StandardCharsets.UTF_8),
                expected.getBytes(StandardCharsets.UTF_8))) {
            throw new DeviceMessageVerificationException("Signed " + field + " does not match request");
        }
    }

    private static String sha256(byte[] body) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
    }
}
