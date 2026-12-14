package com.onecard.access.config;

import com.onecard.common.security.ServletSecurityErrorHandlers;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.Customizer;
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
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class AccessServiceSecurityConfiguration {

    @Bean
    JwtDecoder accessJwtDecoder(@Value("${onecard.security.issuer-uri}") String issuerUri,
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
    SecurityFilterChain accessServiceSecurityFilterChain(HttpSecurity http, JsonMapper jsonMapper,
            @Value("${onecard.access.door-policy.management.enabled:false}") boolean managementEnabled,
            @Value("${onecard.security.callers.door-policy-manage:}") List<String> managementCallers,
            @Value("${onecard.access.audit.query.enabled:false}") boolean auditQueryEnabled,
            @Value("${onecard.security.callers.access-audit-read:}") List<String> auditReaders,
            @Value("${onecard.access.audit.archive.enabled:false}") boolean auditArchiveEnabled,
            @Value("${onecard.security.callers.audit-archive-manage:}") List<String> auditArchiveManagers,
            @Value("${onecard.access.snapshot.management.enabled:false}") boolean snapshotManagementEnabled,
            @Value("${onecard.security.callers.access-snapshot-manage:}") List<String> snapshotManagers,
            @Value("${onecard.access.personnel-sync.enabled:false}") boolean personnelSyncEnabled,
            @Value("${onecard.access.signing-key-rotation.enabled:false}") boolean signingKeyRotationEnabled,
            @Value("${onecard.security.callers.personnel-sync-write:}") List<String> personnelSyncCallers,
            @Value("${onecard.security.callers.signing-key-rotation-manage:}")
                    List<String> signingKeyRotationCallers)
            throws Exception {
        var authenticationEntryPoint = ServletSecurityErrorHandlers.authenticationEntryPoint(
                "onecard-access-service", jsonMapper);
        var accessDeniedHandler = ServletSecurityErrorHandlers.accessDeniedHandler(
                "onecard-access-service", jsonMapper);
        return http.csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .authorizeHttpRequests(authorize -> {
                    authorize.requestMatchers(HttpMethod.GET,
                                    "/actuator/health", "/actuator/health/**", "/actuator/info",
                                    "/actuator/prometheus")
                            .permitAll();
                    authorize.requestMatchers(HttpMethod.GET, "/v3/api-docs/**").permitAll();
                    authorize.requestMatchers("/actuator/**").denyAll();
                    if (managementEnabled) {
                        authorize.requestMatchers(HttpMethod.PUT,
                                        "/api/access/management/v1/tenants/{tenantId}/doors/{doorId}")
                                .access(servicePermission("onecard.access.door-policy.manage", managementCallers));
                        authorize.requestMatchers(HttpMethod.POST,
                                        "/api/access/management/v1/tenants/{tenantId}/door-policies")
                                .access(servicePermission("onecard.access.door-policy.manage", managementCallers));
                        authorize.requestMatchers(HttpMethod.PUT,
                                        "/api/access/management/v1/tenants/{tenantId}/door-policies/{doorType}/{securityZone}/{policyVersion}/publication",
                                        "/api/access/management/v1/tenants/{tenantId}/door-policies/{doorType}/{securityZone}/{policyVersion}/revocation")
                                .access(servicePermission("onecard.access.door-policy.manage", managementCallers));
                    }
                    if (snapshotManagementEnabled) {
                        authorize.requestMatchers(HttpMethod.POST,
                                        "/api/access/management/v1/tenants/{tenantId}/doors/{doorId}/access-snapshot")
                                .access(servicePermission("onecard.access.snapshot.manage", snapshotManagers));
                        authorize.requestMatchers(HttpMethod.GET,
                                        "/api/access/management/v1/tenants/{tenantId}/access-snapshot-deliveries/{deliveryId}")
                                .access(servicePermission("onecard.access.snapshot.manage", snapshotManagers));
                    }
                    if (personnelSyncEnabled) {
                        authorize.requestMatchers(HttpMethod.POST,
                                        "/api/access/internal/v1/tenants/{tenantId}/personnel-events")
                                .access(servicePermission("onecard.access.personnel-sync.write", personnelSyncCallers));
                    }
                    if (signingKeyRotationEnabled) {
                        authorize.requestMatchers(HttpMethod.POST,
                                        "/api/access/management/v1/tenants/{tenantId}/signing-key-rotations")
                                .access(servicePermission("onecard.access.signing-key-rotation.manage",
                                        signingKeyRotationCallers));
                        authorize.requestMatchers(HttpMethod.GET,
                                        "/api/access/management/v1/tenants/{tenantId}/signing-key-rotations/{rotationId}")
                                .access(servicePermission("onecard.access.signing-key-rotation.manage",
                                        signingKeyRotationCallers));
                    }
                    if (auditQueryEnabled) {
                        authorize.requestMatchers(HttpMethod.GET,
                                        "/api/access/audit/v1/tenants/{tenantId}/events")
                                .access(servicePermission("onecard.access.audit.read", auditReaders));
                    }
                    if (auditArchiveEnabled) {
                        authorize.requestMatchers(HttpMethod.POST,
                                        "/api/access/management/v1/tenants/{tenantId}/audit-archives")
                                .access(servicePermission("onecard.access.audit.archive.manage", auditArchiveManagers));
                        authorize.requestMatchers(HttpMethod.GET,
                                        "/api/access/management/v1/tenants/{tenantId}/audit-archives",
                                        "/api/access/management/v1/tenants/{tenantId}/audit-archives/{archiveId}",
                                        "/api/access/management/v1/tenants/{tenantId}/audit-archives/{archiveId}/restoration")
                                .access(servicePermission("onecard.access.audit.archive.manage", auditArchiveManagers));
                    }
                    authorize.anyRequest().denyAll();
                })
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler)
                        .jwt(Customizer.withDefaults()))
                .build();
    }

    private static AuthorizationManager<RequestAuthorizationContext> servicePermission(String requiredScope,
            List<String> allowedCallers) {
        return (authentication, context) -> {
            var current = authentication.get();
            if (!(current instanceof JwtAuthenticationToken jwtAuthentication)) {
                return new AuthorizationDecision(false);
            }
            boolean hasScope = current.getAuthorities().stream()
                    .anyMatch(authority -> authority.getAuthority().equals("SCOPE_" + requiredScope));
            String caller = jwtAuthentication.getToken().getClaimAsString("azp");
            String tokenTenant = jwtAuthentication.getToken().getClaimAsString("tenant_id");
            String pathTenant = context.getVariables().get("tenantId");
            boolean callerAllowed = caller != null && allowedCallers.contains(caller);
            return new AuthorizationDecision(hasScope && callerAllowed && pathTenant != null
                    && pathTenant.equals(tokenTenant));
        };
    }
}
