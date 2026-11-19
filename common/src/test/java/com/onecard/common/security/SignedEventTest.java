package com.onecard.common.security;

import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.util.Base64;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SignedEventTest {
    @Test
    void verifiesBodyAndRoutingMetadataAndRejectsForgery() throws Exception {
        var generator = KeyPairGenerator.getInstance("Ed25519");
        var pair = generator.generateKeyPair();
        var other = generator.generateKeyPair();
        String privateKey = Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded());
        String publicKey = Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());
        String otherKey = Base64.getEncoder().encodeToString(other.getPublic().getEncoded());
        byte[] body = "event body".getBytes(StandardCharsets.UTF_8);
        String signature = SignedEvent.sign(privateKey, "account-events", "APPROVED", "event-1", body);
        assertThat(SignedEvent.verify(publicKey, "account-events", "APPROVED", "event-1", body, signature)).isTrue();
        assertThat(SignedEvent.verify(publicKey, "account-events", "APPROVED", "event-1", new byte[] {1}, signature)).isFalse();
        assertThat(SignedEvent.verify(publicKey, "other-topic", "APPROVED", "event-1", body, signature)).isFalse();
        assertThat(SignedEvent.verify(publicKey, "account-events", "REJECTED", "event-1", body, signature)).isFalse();
        assertThat(SignedEvent.verify(publicKey, "account-events", "APPROVED", "event-2", body, signature)).isFalse();
        assertThat(SignedEvent.verify(otherKey, "account-events", "APPROVED", "event-1", body, signature)).isFalse();
        assertThat(SignedEvent.verify(publicKey, "account-events", "APPROVED", "event-1", body, "invalid!")).isFalse();
        assertThat(SignedEvent.verify(publicKey, "account-events", "APPROVED", "event-1", body, null)).isFalse();
    }

    @Test
    void invalidKeysFailClosed() {
        assertThatThrownBy(() -> SignedEvent.sign("invalid", "topic", "tag", "key", new byte[0]))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SignedEvent.validatePublicKey("invalid"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
