package com.onecard.common.security;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Objects;

public final class SignedEvent {
    public static final String SIGNATURE_PROPERTY = "onecardSignatureV1";

    private SignedEvent() { }

    public static PrivateKey privateKey(String encoded) {
        try {
            return KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(encoded)));
        } catch (GeneralSecurityException | IllegalArgumentException | NullPointerException invalid) {
            throw new IllegalArgumentException("Invalid event signing key", invalid);
        }
    }

    public static PublicKey validatePublicKey(String encoded) {
        try {
            return KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(encoded)));
        } catch (GeneralSecurityException | IllegalArgumentException | NullPointerException invalid) {
            throw new IllegalArgumentException("Invalid event verification key", invalid);
        }
    }

    public static String sign(String key, String topic, String tag, String eventId, byte[] body) {
        return sign(privateKey(key), topic, tag, eventId, body);
    }

    public static String sign(PrivateKey key, String topic, String tag, String eventId, byte[] body) {
        try {
            Signature signature = Signature.getInstance("Ed25519");
            signature.initSign(key);
            update(signature, topic, tag, eventId, body);
            return Base64.getEncoder().encodeToString(signature.sign());
        } catch (GeneralSecurityException invalid) {
            throw new IllegalStateException("Unable to sign event", invalid);
        }
    }

    public static boolean verify(String key, String topic, String tag, String eventId, byte[] body, String encodedSignature) {
        return verify(validatePublicKey(key), topic, tag, eventId, body, encodedSignature);
    }

    public static boolean verify(PublicKey key, String topic, String tag, String eventId, byte[] body, String encodedSignature) {
        if (topic == null || tag == null || eventId == null || body == null || encodedSignature == null) return false;
        try {
            byte[] value = Base64.getDecoder().decode(encodedSignature);
            if (value.length != 64) return false;
            Signature signature = Signature.getInstance("Ed25519");
            signature.initVerify(key);
            update(signature, topic, tag, eventId, body);
            return signature.verify(value);
        } catch (GeneralSecurityException | IllegalArgumentException invalid) {
            return false;
        }
    }

    private static void update(Signature signature, String topic, String tag, String eventId, byte[] body)
            throws GeneralSecurityException {
        part(signature, "onecard-event-v1".getBytes(StandardCharsets.UTF_8));
        part(signature, Objects.requireNonNull(topic).getBytes(StandardCharsets.UTF_8));
        part(signature, Objects.requireNonNull(tag).getBytes(StandardCharsets.UTF_8));
        part(signature, Objects.requireNonNull(eventId).getBytes(StandardCharsets.UTF_8));
        part(signature, Objects.requireNonNull(body));
    }

    private static void part(Signature signature, byte[] value) throws GeneralSecurityException {
        signature.update(ByteBuffer.allocate(Integer.BYTES).putInt(value.length).array());
        signature.update(value);
    }
}
