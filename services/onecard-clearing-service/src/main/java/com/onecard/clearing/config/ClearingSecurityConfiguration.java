package com.onecard.clearing.config;

import com.onecard.common.security.ServletSecurityErrorHandlers;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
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
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
public class ClearingSecurityConfiguration {
    @Bean
    @ConditionalOnProperty(name = "onecard.clearing.api.enabled", havingValue = "true")
    JwtDecoder clearingJwtDecoder(@Value("${onecard.security.issuer-uri}") String issuer,
            @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwks) {
        var decoder = NimbusJwtDecoder.withJwkSetUri(jwks).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer),
                jwt -> hasSupportedAudience(jwt)
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Required audience is missing", null))));
        return decoder;
    }

    static boolean hasSupportedAudience(org.springframework.security.oauth2.jwt.Jwt jwt) {
        return jwt.getAudience().contains("onecard-clearing-service") || jwt.getAudience().contains("onecard-api");
    }

    @Bean
    @Order(0)
    @ConditionalOnProperty(name = "onecard.clearing.api.enabled", havingValue = "true")
    SecurityFilterChain clearingApiSecurity(HttpSecurity http, JsonMapper json,
            @Value("${onecard.clearing.api.allowed-clients:}") List<String> clients,
            @Value("${onecard.clearing.api.read-clients:}") List<String> readClients,
            @Value("${onecard.clearing.api.review-clients:}") List<String> reviewClients,
            @Value("${onecard.clearing.api.approver-clients:}") List<String> approverClients,
            @Value("${onecard.clearing.review.reviewer-role:onecard-auditor}") String reviewerRole,
            @Value("${onecard.clearing.review.approver-role:onecard-admin}") String approverRole) throws Exception {
        var entry = ServletSecurityErrorHandlers.authenticationEntryPoint("onecard-clearing-service", json);
        var denied = ServletSecurityErrorHandlers.accessDeniedHandler("onecard-clearing-service", json);
        return http.securityMatcher("/api/clearing/internal/v1/**", "/api/clearing/v1/admin/**")
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable).httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.POST, "/api/clearing/internal/v1/reconciliation/imports",
                                "/api/clearing/internal/v1/reconciliation/imports/*/alipay-trade-bill")
                        .access((authentication, context) -> new AuthorizationDecision(
                                allowed(authentication.get(), clients, "onecard.clearing.reconciliation.import")))
                        .requestMatchers(HttpMethod.GET,
                                "/api/clearing/internal/v1/reconciliation/imports/*/differences",
                                "/api/clearing/internal/v1/reconciliation/imports/*/differences/*/review",
                                "/api/clearing/internal/v1/reconciliation/reports/batches")
                        .access((authentication, context) -> new AuthorizationDecision(
                                allowed(authentication.get(), readClients, "onecard.clearing.reconciliation.read")))
                        .requestMatchers(HttpMethod.GET, "/api/clearing/v1/admin/reconciliation-batches")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-admin")
                                        || hasRealmRole(authentication.get(), "onecard-auditor")))
                        .requestMatchers(HttpMethod.GET,
                                "/api/clearing/v1/admin/reconciliation-batches/*/differences",
                                "/api/clearing/v1/admin/reconciliation-batches/*/differences/*/review")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-admin")
                                        || hasRealmRole(authentication.get(), "onecard-auditor")))
                        .requestMatchers(HttpMethod.GET,
                                "/api/clearing/v1/admin/merchants",
                                "/api/clearing/v1/admin/merchants/*/terminals",
                                "/api/clearing/v1/admin/merchants/audit-records",
                                "/api/clearing/v1/admin/voucher-settlements",
                                "/api/clearing/v1/admin/voucher-settlements/*/items",
                                "/api/clearing/v1/admin/voucher-settlements/*/payments")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-admin")))
                        .requestMatchers(HttpMethod.GET, "/api/clearing/v1/admin/audit-records")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-admin")
                                        || hasRealmRole(authentication.get(), "onecard-auditor")))
                        .requestMatchers(HttpMethod.POST, "/api/clearing/v1/admin/merchants")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-admin")))
                        .requestMatchers(HttpMethod.PUT, "/api/clearing/v1/admin/merchants/*/terminals")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-admin")))
                        .requestMatchers(HttpMethod.PATCH, "/api/clearing/v1/admin/merchants/*/status")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-admin")))
                        .requestMatchers(HttpMethod.POST,
                                "/api/clearing/v1/admin/voucher-settlements",
                                "/api/clearing/v1/admin/voucher-settlements/items/*/payments")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-admin")))
                        .requestMatchers(HttpMethod.POST,
                                "/api/clearing/v1/admin/reconciliation-batches/*/differences/*/review")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-auditor")))
                        .requestMatchers(HttpMethod.POST,
                                "/api/clearing/v1/admin/reconciliation-batches/*/differences/*/approval")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-admin")))
                        .requestMatchers(HttpMethod.POST,
                                "/api/clearing/internal/v1/reconciliation/imports/*/differences/*/review")
                        .access((authentication, context) -> new AuthorizationDecision(
                                new ClearingUserAuthorization(reviewClients, reviewerRole,
                                        "onecard.clearing.reconciliation.review").isAllowed(authentication.get())))
                        .requestMatchers(HttpMethod.POST,
                                "/api/clearing/internal/v1/reconciliation/imports/*/differences/*/approval")
                        .access((authentication, context) -> new AuthorizationDecision(
                                new ClearingUserAuthorization(approverClients, approverRole,
                                        "onecard.clearing.reconciliation.approve").isAllowed(authentication.get())))
                        .anyRequest().denyAll())
                .exceptionHandling(errors -> errors.authenticationEntryPoint(entry).accessDeniedHandler(denied))
                .oauth2ResourceServer(resource -> resource.authenticationEntryPoint(entry).accessDeniedHandler(denied)
                        .jwt(jwt -> { }))
                .build();
    }

    @Bean
    @Order(1)
    SecurityFilterChain clearingManagementSecurity(HttpSecurity http) throws Exception {
        return http.securityMatcher("/actuator/**").csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**",
                                "/actuator/info", "/actuator/prometheus").permitAll()
                        .anyRequest().denyAll())
                .build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain denyUnmatchedClearingRequests(HttpSecurity http) throws Exception {
        return http.securityMatcher("/**").csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, "/v3/api-docs/**").permitAll()
                        .anyRequest().denyAll()).build();
    }

    private static boolean allowed(org.springframework.security.core.Authentication authentication,
            List<String> clients, String requiredScope) {
        if (!(authentication instanceof JwtAuthenticationToken token)) return false;
        String client = token.getToken().getClaimAsString("azp");
        return client != null && clients.contains(client) && token.getAuthorities().stream()
                .anyMatch(authority -> ("SCOPE_" + requiredScope).equals(authority.getAuthority()));
    }

    private static boolean hasRealmRole(org.springframework.security.core.Authentication authentication, String requiredRole) {
        if (!(authentication instanceof JwtAuthenticationToken token)) return false;
        Object realmAccessClaim = token.getToken().getClaims().get("realm_access");
        if (!(realmAccessClaim instanceof java.util.Map<?, ?> realmAccess)) return false;
        Object rolesClaim = realmAccess.get("roles");
        return rolesClaim instanceof java.util.Collection<?> roles && roles.contains(requiredRole);
    }
}
