package com.onecard.account.config;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import static org.assertj.core.api.Assertions.assertThat;

class ReviewUserAuthorizationTest {
    @Test
    void requiresAnAllowedUserClientSessionScopeAndAdminRole() {
        var authorization = new ReviewUserAuthorization(List.of("review-console"), "onecard-admin");
        assertThat(authorization.isAllowed(token("review-console", "person-1", "session-1", "Bearer",
                "onecard.account.review", List.of("onecard-admin")))).isTrue();
        assertThat(authorization.isAllowed(token("other-client", "person-1", "session-1", "Bearer",
                "onecard.account.review", List.of("onecard-admin")))).isFalse();
        assertThat(authorization.isAllowed(token("review-console", "person-1", null, "Bearer",
                "onecard.account.review", List.of("onecard-admin")))).isFalse();
        assertThat(authorization.isAllowed(token("review-console", "person-1", "session-1", "ID",
                "onecard.account.review", List.of("onecard-admin")))).isFalse();
        assertThat(authorization.isAllowed(token("review-console", "person-1", "session-1", "Bearer",
                "other", List.of("onecard-admin")))).isFalse();
        assertThat(authorization.isAllowed(token("review-console", "person-1", "session-1", "Bearer",
                "onecard.account.review", List.of("onecard-auditor")))).isFalse();
        assertThat(authorization.isAllowed(token("review-console", "", "session-1", "Bearer",
                "onecard.account.review", List.of("onecard-admin")))).isFalse();
        var compensation = new ReviewUserAuthorization(List.of("review-console"), "onecard-admin", "onecard.account.compensate");
        assertThat(compensation.isAllowed(token("review-console", "person-1", "session-1", "Bearer",
                "onecard.account.review", List.of("onecard-admin")))).isFalse();
        assertThat(compensation.isAllowed(token("review-console", "person-1", "session-1", "Bearer",
                "onecard.account.compensate", List.of("onecard-admin")))).isTrue();
    }

    private static JwtAuthenticationToken token(String client, String subject, String session, String type,
            String scope, List<String> roles) {
        var builder = Jwt.withTokenValue("token").header("alg", "RS256").subject(subject)
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60))
                .claim("azp", client).claim("typ", type).claim("scope", scope)
                .claim("realm_access", Map.of("roles", roles));
        if (session != null) builder.claim("sid", session);
        return new JwtAuthenticationToken(builder.build());
    }
}
