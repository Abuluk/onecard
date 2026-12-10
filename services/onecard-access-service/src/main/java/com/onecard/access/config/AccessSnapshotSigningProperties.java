package com.onecard.access.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "onecard.access.snapshot.signing")
public record AccessSnapshotSigningProperties(
        String keyId,
        String signatureAlgorithm,
        String privateKeyPkcs8Base64,
        String publicKeyX509Base64,
        String keyStorePath,
        boolean allowEphemeralKey) {
}
