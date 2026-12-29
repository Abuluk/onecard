package com.onecard.transaction.config;

import com.onecard.common.security.ServletSecurityErrorHandlers;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "onecard.transaction.api.enabled", havingValue = "true")
public class TransactionApiSecurityConfiguration {
    @Bean
    JwtDecoder transactionJwtDecoder(@Value("${onecard.security.issuer-uri}") String issuer,
            @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwks) {
        var decoder = NimbusJwtDecoder.withJwkSetUri(jwks).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer),
                jwt -> (jwt.getAudience().contains("onecard-transaction-service")
                        || jwt.getAudience().contains("onecard-api")) ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Required audience is missing", null))));
        return decoder;
    }

    @Bean
    @Order(0)
    SecurityFilterChain transactionApiSecurity(HttpSecurity http, JsonMapper json,
            @Value("#{'${onecard.transaction.api.allowed-clients:}'.split(',')}") List<String> debitClients,
            @Value("#{'${onecard.transaction.credit.allowed-clients:}'.split(',')}") List<String> creditClients,
            @Value("#{'${onecard.transaction.reconciliation.allowed-clients:onecard-clearing-to-transaction}'.split(',')}")
            List<String> reconciliationClients,
            @Value("#{'${onecard.transaction.device-consumer.dlq-replay.allowed-clients:}'.split(',')}")
            List<String> dlqReplayClients) throws Exception {
        var entry = ServletSecurityErrorHandlers.authenticationEntryPoint("onecard-transaction-service", json);
        var denied = ServletSecurityErrorHandlers.accessDeniedHandler("onecard-transaction-service", json);
        return http.securityMatcher("/api/transactions/internal/v1/**", "/api/transactions/v1/me/**",
                        "/api/transactions/v1/admin/**")
                .csrf(AbstractHttpConfigurer::disable).formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable).logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, "/api/transactions/v1/me/transactions")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-user")))
                        .requestMatchers(HttpMethod.GET, "/api/transactions/v1/me/vouchers",
                                "/api/transactions/v1/me/vouchers/campaigns",
                                "/api/transactions/v1/me/vouchers/redemptions")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-user")))
                        .requestMatchers(HttpMethod.POST, "/api/transactions/v1/me/vouchers/campaigns/*/claims")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-user")))
                        .requestMatchers(HttpMethod.GET, "/api/transactions/v1/admin/discounts",
                                "/api/transactions/v1/admin/transactions",
                                "/api/transactions/v1/admin/summary")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-admin")))
                        .requestMatchers(HttpMethod.POST, "/api/transactions/v1/admin/transactions/*/reversals",
                                "/api/transactions/v1/admin/discounts", "/api/transactions/v1/admin/discounts/drafts",
                                "/api/transactions/v1/admin/discounts/*/retire")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-admin")))
                        .requestMatchers(HttpMethod.GET, "/api/transactions/v1/admin/vouchers/campaigns",
                                "/api/transactions/v1/admin/vouchers/approvals",
                                "/api/transactions/v1/admin/vouchers/redemptions")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-admin")))
                        .requestMatchers(HttpMethod.POST, "/api/transactions/v1/admin/vouchers/campaigns",
                                "/api/transactions/v1/admin/vouchers/approvals/*/decisions")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-admin")))
                        .requestMatchers(HttpMethod.PATCH, "/api/transactions/v1/admin/vouchers/campaigns/*/status",
                                "/api/transactions/v1/admin/discounts/*/status")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-admin")))
                        .requestMatchers(HttpMethod.POST, "/api/transactions/internal/v1/debits")
                        .access((authentication, context) -> new AuthorizationDecision(
                                allowed(authentication.get(), debitClients, "onecard.transaction.debit")))
                        .requestMatchers(HttpMethod.GET, "/api/transactions/internal/v1/debits/*")
                        .access((authentication, context) -> new AuthorizationDecision(
                                allowed(authentication.get(), debitClients, "onecard.transaction.debit")))
                        .requestMatchers(HttpMethod.POST, "/api/transactions/internal/v1/device-consumptions")
                        .access((authentication, context) -> new AuthorizationDecision(
                                allowed(authentication.get(), debitClients, "onecard.transaction.debit")))
                        .requestMatchers(HttpMethod.POST, "/api/transactions/internal/v1/credits")
                        .access((authentication, context) -> new AuthorizationDecision(
                                allowed(authentication.get(), creditClients, "onecard.transaction.credit")))
                        .requestMatchers(HttpMethod.POST, "/api/transactions/internal/v1/credits/*/outcome")
                        .access((authentication, context) -> new AuthorizationDecision(
                                allowed(authentication.get(), creditClients, "onecard.transaction.credit")))
                        .requestMatchers(HttpMethod.GET, "/api/transactions/internal/v1/credits/*")
                        .access((authentication, context) -> new AuthorizationDecision(
                                allowed(authentication.get(), creditClients, "onecard.transaction.credit")))
                        .requestMatchers(HttpMethod.GET,
                                "/api/transactions/internal/v1/reconciliation/snapshots",
                                "/api/transactions/internal/v1/reconciliation/voucher-redemptions")
                        .access((authentication, context) -> new AuthorizationDecision(
                                allowed(authentication.get(), reconciliationClients,
                                        "onecard.transaction.reconciliation.read")))
                        .requestMatchers(HttpMethod.POST,
                                "/api/transactions/internal/v1/device-consumption-dlq/*/replays")
                        .access((authentication, context) -> new AuthorizationDecision(allowed(authentication.get(),
                                dlqReplayClients, "onecard.transaction.device-consumption.dlq.replay")))
                        .requestMatchers(HttpMethod.GET,
                                "/api/transactions/internal/v1/device-consumption-dlq/*/replays/*")
                        .access((authentication, context) -> new AuthorizationDecision(allowed(authentication.get(),
                                dlqReplayClients, "onecard.transaction.device-consumption.dlq.replay")))
                        .anyRequest().denyAll())
                .exceptionHandling(errors -> errors.authenticationEntryPoint(entry).accessDeniedHandler(denied))
                .oauth2ResourceServer(resource -> resource.authenticationEntryPoint(entry).accessDeniedHandler(denied).jwt(jwt -> { }))
                .build();
    }

    private static boolean allowed(org.springframework.security.core.Authentication authentication, List<String> clients,
            String requiredScope) {
        if (!(authentication instanceof JwtAuthenticationToken token)) return false;
        String client = token.getToken().getClaimAsString("azp");
        return client != null && !client.isBlank() && clients.contains(client) && token.getAuthorities().stream()
                .anyMatch(authority -> ("SCOPE_" + requiredScope).equals(authority.getAuthority()));
    }

    private static boolean hasRealmRole(
            org.springframework.security.core.Authentication authentication, String requiredRole) {
        if (!(authentication instanceof JwtAuthenticationToken token)) return false;
        Object realmAccessClaim = token.getToken().getClaims().get("realm_access");
        if (!(realmAccessClaim instanceof java.util.Map<?, ?> realmAccess)) return false;
        Object rolesClaim = realmAccess.get("roles");
        return rolesClaim instanceof java.util.Collection<?> roles && roles.contains(requiredRole);
    }
}
