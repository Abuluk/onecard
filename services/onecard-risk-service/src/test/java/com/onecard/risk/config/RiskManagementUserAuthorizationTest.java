package com.onecard.risk.config;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import static org.assertj.core.api.Assertions.assertThat;

class RiskManagementUserAuthorizationTest {
    @Test
    void anEmptyConfiguredClientListCannotAuthorizeABlankTokenClient() {
        var token = Jwt.withTokenValue("test").header("alg", "RS256").subject("operator")
                .claim("azp", "").claim("sid", "session").claim("typ", "Bearer")
                .claim("scope", "onecard.risk.rules.manage")
                .claim("realm_access", Map.of("roles", List.of("onecard-admin"))).build();
        var permission = new RiskManagementUserAuthorization(List.of(""), "onecard-admin");
        assertThat(permission.isAllowed(new JwtAuthenticationToken(token))).isFalse();
    }
}
