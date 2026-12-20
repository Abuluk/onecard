package com.onecard.risk.config;

import org.springframework.beans.factory.annotation.Value;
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
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import tools.jackson.databind.json.JsonMapper;
import java.util.List;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class RiskServiceSecurityConfiguration {

    @Bean
    JwtDecoder jwtDecoder(
            @Value("${onecard.security.issuer-uri}") String issuerUri,
            @Value("${onecard.security.audience}") String audience,
            @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwkSetUri) {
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
