package com.onecard.clearing.config;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import static org.assertj.core.api.Assertions.assertThat;

class ClearingSecurityConfigurationTest {
    @Test
    void acceptsTheFrontendApiAudienceAndTheServiceAudience() {
        Jwt frontendToken = Jwt.withTokenValue("frontend-token").header("alg", "none")
                .audience(java.util.List.of("onecard-api")).build();
        Jwt serviceToken = Jwt.withTokenValue("service-token").header("alg", "none")
                .audience(java.util.List.of("onecard-clearing-service")).build();
        Jwt unrelatedToken = Jwt.withTokenValue("unrelated-token").header("alg", "none")
                .audience(java.util.List.of("another-api")).build();

        assertThat(ClearingSecurityConfiguration.hasSupportedAudience(frontendToken)).isTrue();
        assertThat(ClearingSecurityConfiguration.hasSupportedAudience(serviceToken)).isTrue();
        assertThat(ClearingSecurityConfiguration.hasSupportedAudience(unrelatedToken)).isFalse();
    }
}
