package com.onecard.risk.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.http.HttpMethod;
import com.onecard.common.security.ServletSecurityErrorHandlers;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.annotation.Order;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import tools.jackson.databind.json.JsonMapper;
import java.util.Collection;
import java.util.List;
import java.util.Map;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class RiskServiceSecurityConfiguration {

    @Bean
    JwtDecoder jwtDecoder(
            @Value("${onecard.security.issuer-uri}") String issuerUri,
            @Value("${onecard.security.audience}") String audience,
            @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwkSetUri) {
        return decoder(issuerUri, audience, jwkSetUri);
    }

    private static JwtDecoder decoder(String issuerUri, String audience, String jwkSetUri) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        OAuth2TokenValidator<Jwt> audienceValidator = jwt -> jwt.getAudience().contains(audience)
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("invalid_token", "Required audience is missing", null));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuerUri), audienceValidator));
        return decoder;
    }

    @Bean
    @Order(0)
    @ConditionalOnProperty(name = "onecard.risk.api.enabled", havingValue = "true")
    SecurityFilterChain riskPortalSecurityFilterChain(HttpSecurity http, JsonMapper jsonMapper,
            @Value("${onecard.security.issuer-uri}") String issuerUri,
            @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwkSetUri,
            @Value("${onecard.risk.portal.audience:onecard-api}") String audience,
            @Value("${onecard.risk.portal.client-id:onecard-web}") String clientId,
            @Value("${onecard.risk.portal.user-role:onecard-user}") String userRole,
            @Value("${onecard.risk.management.admin-role:onecard-admin}") String adminRole) throws Exception {
        var entry = ServletSecurityErrorHandlers.authenticationEntryPoint("onecard-risk-service", jsonMapper);
        var denied = ServletSecurityErrorHandlers.accessDeniedHandler("onecard-risk-service", jsonMapper);
        var management = new RiskManagementUserAuthorization(List.of(clientId), adminRole);
        return http.securityMatcher("/api/risk/v1/**")
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(entry).accessDeniedHandler(denied))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(HttpMethod.GET, "/api/risk/v1/me/limits")
                        .access((authentication, context) ->
                                new AuthorizationDecision(portalUser(authentication.get(), clientId, userRole)))
                        .requestMatchers(HttpMethod.GET, "/api/risk/v1/admin/rules", "/api/risk/v1/admin/blacklist")
                        .access((authentication, context) -> new AuthorizationDecision(management.isAllowed(authentication.get())))
                        .requestMatchers(HttpMethod.POST, "/api/risk/v1/admin/rules", "/api/risk/v1/admin/rules/*/rollback",
                                "/api/risk/v1/admin/rules/drafts", "/api/risk/v1/admin/rules/*/activate",
                                "/api/risk/v1/admin/blacklist", "/api/risk/v1/admin/blacklist/*/revoke")
                        .access((authentication, context) -> new AuthorizationDecision(management.isAllowed(authentication.get())))
                        .anyRequest().denyAll())
                .oauth2ResourceServer(server -> server.authenticationEntryPoint(entry).accessDeniedHandler(denied)
                        .jwt(jwt -> jwt.decoder(decoder(issuerUri, audience, jwkSetUri))))
                .build();
    }

    private static boolean portalUser(org.springframework.security.core.Authentication authentication, String clientId,
            String role) {
        if (!(authentication instanceof JwtAuthenticationToken jwt)) return false;
        var claims = jwt.getToken().getClaims();
        return clientId.equals(claims.get("azp"))
                && claims.get("sub") instanceof String subject && !subject.isBlank()
                && claims.get("realm_access") instanceof Map<?, ?> access
                && access.get("roles") instanceof Collection<?> roles && roles.contains(role);
    }

    @Bean
    SecurityFilterChain riskServiceSecurityFilterChain(
            HttpSecurity http,
            JsonMapper jsonMapper,
            @Value("${onecard.security.required-scope}") String requiredScope,
            @Value("${onecard.risk.api.enabled:false}") boolean apiEnabled,
            @Value("${onecard.risk.management.enabled:false}") boolean managementEnabled,
            @Value("#{'${onecard.risk.management.allowed-clients:}'.split(',')}") List<String> managementClients,
            @Value("${onecard.risk.management.admin-role:onecard-admin}") String managementRole,
            @Value("#{'${onecard.security.callers.evaluate:onecard-transaction-to-risk}'.split(',')}") List<String> evaluateCallers,
            @Value("#{'${onecard.security.callers.outcome:onecard-transaction-to-risk}'.split(',')}") List<String> outcomeCallers,
            @Value("#{'${onecard.security.callers.rules-publish:}'.split(',')}") List<String> rulesCallers,
            Environment environment) throws Exception {
        var authenticationEntryPoint = ServletSecurityErrorHandlers.authenticationEntryPoint(
                "onecard-risk-service", jsonMapper);
        var accessDeniedHandler = ServletSecurityErrorHandlers.accessDeniedHandler(
                "onecard-risk-service", jsonMapper);
        return http.csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .authorizeHttpRequests(authorize -> {
                    authorize.requestMatchers(HttpMethod.GET, "/v3/api-docs/**").permitAll();
                    if (managementEnabled) {
                        var management = new RiskManagementUserAuthorization(managementClients, managementRole);
                        authorize.requestMatchers(HttpMethod.POST, "/api/risk/internal/v2/rules",
                                        "/api/risk/internal/v2/rules/*/rollback", "/api/risk/internal/v2/blacklist",
                                        "/api/risk/internal/v2/blacklist/*/revoke")
                                .access((authentication, context) ->
                                        new AuthorizationDecision(management.isAllowed(authentication.get())));
                    }
                    if (apiEnabled) {
                        authorize.requestMatchers(HttpMethod.POST, "/api/risk/internal/v1/decisions")
                                .access(servicePermission("onecard.risk.evaluate", evaluateCallers));
                        authorize.requestMatchers(HttpMethod.POST, "/api/risk/internal/v1/decisions/*/outcome")
                                .access(servicePermission("onecard.risk.outcome", outcomeCallers));
                    }
                    authorize.requestMatchers(HttpMethod.POST, "/api/risk/internal/v1/rules/**",
                                    "/api/risk/internal/v1/blacklist/**", "/api/risk/internal/v1/blacklist")
                            .access(servicePermission("onecard.risk.rules.manage", rulesCallers));
                    authorize
                        .requestMatchers(HttpMethod.GET,
                                "/actuator/health", "/actuator/health/**", "/actuator/info", "/actuator/prometheus")
                        .permitAll()
                        .requestMatchers("/actuator/**")
                        .denyAll()
                        .requestMatchers("/api/risk/internal/v1/**")
                        .denyAll()
                        .requestMatchers("/test/**")
                        .access((authentication, context) -> new AuthorizationDecision(
                                environment.acceptsProfiles(Profiles.of("test"))
                                        && authentication.get().getAuthorities().stream()
                                        .anyMatch(authority -> authority.getAuthority().equals("SCOPE_" + requiredScope))))
                        .requestMatchers(HttpMethod.POST, "/api/risk/internal/v1/decisions")
                        .access(servicePermission("onecard.risk.evaluate", evaluateCallers))
                        .requestMatchers(HttpMethod.POST, "/api/risk/internal/v1/decisions/*/outcome")
                        .access(servicePermission("onecard.risk.outcome", outcomeCallers))
                        .anyRequest()
                        .denyAll();
                })
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler)
                        .jwt(Customizer.withDefaults()))
                .build();
    }

    private static AuthorizationManager<RequestAuthorizationContext> servicePermission(
            String requiredScope, List<String> allowedCallers) {
        return (authentication, context) -> {
            var current = authentication.get();
            if (!(current instanceof JwtAuthenticationToken jwtAuthentication)) {
                return new AuthorizationDecision(false);
            }
            boolean hasScope = current.getAuthorities().stream()
                    .anyMatch(authority -> authority.getAuthority().equals("SCOPE_" + requiredScope));
            String caller = jwtAuthentication.getToken().getClaimAsString("azp");
            boolean callerAllowed = caller != null && allowedCallers.stream().anyMatch(caller::equals);
            return new AuthorizationDecision(hasScope && callerAllowed);
        };
    }
}
