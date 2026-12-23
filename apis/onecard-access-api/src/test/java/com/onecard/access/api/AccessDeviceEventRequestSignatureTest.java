package com.onecard.access.api;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class AccessDeviceEventRequestSignatureTest {

    @Test
    void signsCanonicalJsonAndAcceptsOnlyARecentMatchingRequest() {
        String firstBodyDigest = AccessDeviceEventRequestSignature.bodyDigest(
                "{\"tenantId\":\"default\",\"messageId\":\"event-1\"}".getBytes());
        String reorderedBodyDigest = AccessDeviceEventRequestSignature.bodyDigest(
                "{\"messageId\":\"event-1\",\"tenantId\":\"default\"}".getBytes());
        String timestamp = "1797922800";
        Instant now = Instant.ofEpochSecond(1797922800);
        String signature = AccessDeviceEventRequestSignature.sign("test-shared-secret", timestamp, "POST",
                "/api/access/internal/v1/tenants/default/device-events", firstBodyDigest);

        assertThat(reorderedBodyDigest).isEqualTo(firstBodyDigest);
        assertThat(AccessDeviceEventRequestSignature.verify("test-shared-secret", timestamp, "POST",
                "/api/access/internal/v1/tenants/default/device-events", firstBodyDigest, signature, now)).isTrue();
        assertThat(AccessDeviceEventRequestSignature.verify("wrong-secret", timestamp, "POST",
                "/api/access/internal/v1/tenants/default/device-events", firstBodyDigest, signature, now)).isFalse();
        assertThat(AccessDeviceEventRequestSignature.verify("test-shared-secret", timestamp, "POST",
                "/api/access/internal/v1/tenants/default/device-events", firstBodyDigest, signature,
                now.plusSeconds(121))).isFalse();
    }
}
