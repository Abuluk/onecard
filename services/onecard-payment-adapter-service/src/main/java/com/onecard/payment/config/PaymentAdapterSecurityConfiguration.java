package com.onecard.payment.config;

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
@ConditionalOnProperty(name = "onecard.payment.api.enabled", havingValue = "true")
public class PaymentAdapterSecurityConfiguration {
    @Bean
    JwtDecoder paymentAdapterJwtDecoder(@Value("${onecard.security.issuer-uri}") String issuer,
            @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwks) {
        var decoder = NimbusJwtDecoder.withJwkSetUri(jwks).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer),
                jwt -> (jwt.getAudience().contains("onecard-payment-adapter-service")
                        || jwt.getAudience().contains("onecard-api"))
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token",
                                "Required audience is missing", null))));
        return decoder;
    }

    @Bean
    @Order(0)
    SecurityFilterChain paymentAdapterSecurity(HttpSecurity http, JsonMapper json,
            @Value("#{'${onecard.payment.api.allowed-clients:}'.split(',')}") List<String> clients,
            @Value("#{'${onecard.payment.reconciliation.allowed-clients:}'.split(',')}")
                    List<String> reconciliationClients) throws Exception {
        var entry = ServletSecurityErrorHandlers.authenticationEntryPoint("onecard-payment-adapter-service", json);
        var denied = ServletSecurityErrorHandlers.accessDeniedHandler("onecard-payment-adapter-service", json);
        return http.securityMatcher("/api/payment-adapter/internal/v1/**", "/api/payments/v1/me/recharge-orders/**",
                        "/api/payments/v1/admin/**")
                .csrf(AbstractHttpConfigurer::disable).formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable).logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET,
                                "/api/payments/v1/me/recharge-orders",
                                "/api/payments/v1/me/recharge-orders/options",
                                "/api/payments/v1/me/recharge-orders/refunds",
                                "/api/payments/v1/me/recharge-orders/*")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-user")))
                        .requestMatchers(HttpMethod.POST, "/api/payments/v1/me/recharge-orders")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-user")))
                        .requestMatchers(HttpMethod.POST, "/api/payments/v1/me/recharge-orders/*/refresh")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-user")))
                        .requestMatchers(HttpMethod.POST, "/api/payments/v1/me/recharge-orders/*/qr-code")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-user")))
                        .requestMatchers(HttpMethod.GET,
                                "/api/payments/v1/admin/channels",
                                "/api/payments/v1/admin/payments",
                                "/api/payments/v1/admin/recharge-orders",
                                "/api/payments/v1/admin/refunds",
                                "/api/payments/v1/admin/closure-refunds/*/quote",
                                "/api/payments/v1/admin/summary",
                                "/api/payments/v1/admin/audit-records")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-admin")))
                        .requestMatchers(HttpMethod.PUT, "/api/payments/v1/admin/channels/*")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-admin")))
                        .requestMatchers(HttpMethod.POST, "/api/payments/v1/admin/refunds",
                                "/api/payments/v1/admin/closure-refunds",
                                "/api/payments/v1/admin/refunds/*/refresh")
                                .access((authentication, context) -> new AuthorizationDecision(
                                        hasRealmRole(authentication.get(), "onecard-admin")))
                        .requestMatchers(HttpMethod.POST, "/api/payment-adapter/internal/v1/credits/confirmed")
                        .access((authentication, context) -> new AuthorizationDecision(
                                allowed(authentication.get(), clients)))
                        .requestMatchers(HttpMethod.GET, "/api/payment-adapter/internal/v1/credits/*")
                        .access((authentication, context) -> new AuthorizationDecision(
                                allowed(authentication.get(), clients)))
                        .requestMatchers(HttpMethod.GET, "/api/payment-adapter/internal/v1/reconciliation/snapshots")
                        .access((authentication, context) -> new AuthorizationDecision(allowed(authentication.get(),
                                reconciliationClients, "onecard.payment.reconciliation.read")))
                        .requestMatchers(HttpMethod.POST, "/api/payment-adapter/internal/v1/payments",
                                "/api/payment-adapter/internal/v1/payments/*/close",
                                "/api/payment-adapter/internal/v1/payments/*/refunds",
                                "/api/payment-adapter/internal/v1/reconciliation/imports")
                        .access((authentication, context) -> new AuthorizationDecision(allowed(authentication.get(),
                                clients, "onecard.payment.intent.manage")))
                        .requestMatchers(HttpMethod.GET, "/api/payment-adapter/internal/v1/payments/*",
                                "/api/payment-adapter/internal/v1/payments/*/query",
                                "/api/payment-adapter/internal/v1/refunds/*")
                        .access((authentication, context) -> new AuthorizationDecision(allowed(authentication.get(),
                                clients, "onecard.payment.intent.manage")))
                        .anyRequest().denyAll())
                .exceptionHandling(errors -> errors.authenticationEntryPoint(entry).accessDeniedHandler(denied))
                .oauth2ResourceServer(resource -> resource.authenticationEntryPoint(entry).accessDeniedHandler(denied)
                        .jwt(jwt -> { }))
                .build();
    }

    private static boolean allowed(org.springframework.security.core.Authentication authentication, List<String> clients) {
        return allowed(authentication, clients, "onecard.payment.credit.confirm");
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
