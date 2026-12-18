package com.onecard.notification.config;

import com.onecard.common.security.ServletSecurityErrorHandlers;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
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
@ConditionalOnProperty(name = "onecard.notification.api.enabled", havingValue = "true")
@SecurityScheme(name = "bearerAuth", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
public class NotificationApiSecurityConfiguration {
    @Bean
    JwtDecoder notificationJwtDecoder(@Value("${onecard.security.issuer-uri}") String issuer,
            @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwks,
            @Value("${onecard.security.audience:onecard-notification-service}") String audience) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwks).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer), jwt ->
                (jwt.getAudience().contains(audience) || jwt.getAudience().contains("onecard-api"))
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token",
                                "Required audience is missing", null))));
        return decoder;
    }

    @Bean
    @Order(0)
    SecurityFilterChain notificationApiSecurity(HttpSecurity http, JsonMapper json,
            @Value("#{'${onecard.notification.api.allowed-clients:}'.split(',')}") List<String> clients,
            @Value("${onecard.notification.api.query-scope:onecard.notification.query}") String queryScope,
            @Value("${onecard.notification.api.manage-scope:onecard.notification.manage}") String manageScope,
            @Value("${onecard.notification.api.replay-scope:onecard.notification.replay}") String replayScope)
            throws Exception {
        var entry = ServletSecurityErrorHandlers.authenticationEntryPoint("onecard-notification-service", json);
        var denied = ServletSecurityErrorHandlers.accessDeniedHandler("onecard-notification-service", json);
        return http.securityMatcher("/api/notifications/**")
                .csrf(AbstractHttpConfigurer::disable).formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable).logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, "/api/notifications/v1/me/preferences")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-user")))
                        .requestMatchers(HttpMethod.PUT, "/api/notifications/v1/me/preferences")
                        .access((authentication, context) -> new AuthorizationDecision(
                                hasRealmRole(authentication.get(), "onecard-user")))
                        .requestMatchers(HttpMethod.GET, "/api/notifications/internal/v1/notifications/**")
                        .access((authentication, context) -> new AuthorizationDecision(
                                allowed(authentication.get(), clients, queryScope)))
                        .requestMatchers(HttpMethod.GET, "/api/notifications/internal/v1/dead-letters")
                        .access((authentication, context) -> new AuthorizationDecision(
                                allowed(authentication.get(), clients, manageScope)))
                        .requestMatchers(HttpMethod.POST, "/api/notifications/internal/v1/notifications/*/replays")
                        .access((authentication, context) -> new AuthorizationDecision(
                                allowed(authentication.get(), clients, replayScope)))
                        .requestMatchers(HttpMethod.GET, "/api/notifications/v1/preferences/**")
                        .access((authentication, context) -> new AuthorizationDecision(
                                allowed(authentication.get(), clients, queryScope)))
                        .requestMatchers(HttpMethod.PUT, "/api/notifications/v1/preferences")
                        .access((authentication, context) -> new AuthorizationDecision(
                                allowed(authentication.get(), clients, manageScope)))
                        .requestMatchers("/api/notifications/internal/v1/templates/**")
                        .access((authentication, context) -> new AuthorizationDecision(
                                allowed(authentication.get(), clients, manageScope)))
                        .anyRequest().denyAll())
                .exceptionHandling(errors -> errors.authenticationEntryPoint(entry).accessDeniedHandler(denied))
                .oauth2ResourceServer(resource -> resource.authenticationEntryPoint(entry).accessDeniedHandler(denied)
                        .jwt(jwt -> { }))
                .build();
    }

    @Bean
    @Order(1)
    SecurityFilterChain notificationDocumentationSecurity(HttpSecurity http) throws Exception {
        return http.securityMatcher("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html")
                .csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                .build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain notificationOperationalSecurity(HttpSecurity http) throws Exception {
        return http.csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**",
                                "/actuator/info", "/actuator/prometheus").permitAll()
                        .anyRequest().denyAll())
                .build();
    }

    private static boolean allowed(org.springframework.security.core.Authentication authentication, List<String> clients,
            String scope) {
        if (!(authentication instanceof JwtAuthenticationToken token)) return false;
        String client = token.getToken().getClaimAsString("azp");
        return client != null && clients.stream().map(String::trim).anyMatch(client::equals)
                && token.getAuthorities().stream().anyMatch(authority -> ("SCOPE_" + scope)
                        .equals(authority.getAuthority()));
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
