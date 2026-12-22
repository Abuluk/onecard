package com.onecard.device.config;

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
public class DeviceServiceSecurityConfiguration {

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
    SecurityFilterChain deviceServiceSecurityFilterChain(
            HttpSecurity http,
            JsonMapper jsonMapper,
            @Value("${onecard.device.registry.enabled:false}") boolean registryEnabled,
            @Value("${onecard.device.registry.browser-admin.tenant-id:}") String browserAdminTenantId,
            @Value("${onecard.device.outbox.enabled:false}") boolean outboxEnabled,
            @Value("${onecard.device.internal.registry-read.enabled:false}") boolean internalReadEnabled,
            @Value("${onecard.device.access-capability.management-enabled:false}") boolean capabilityManagementEnabled,
            @Value("${onecard.device.access-snapshot.enabled:false}") boolean accessSnapshotEnabled,
            @Value("${onecard.device.signing-key-rotation.enabled:false}") boolean signingKeyRotationEnabled,
            @Value("${onecard.device.protocol.enabled:false}") boolean protocolEnabled,
            @Value("${onecard.security.callers.registry-manage:}") List<String> registryManagers,
            @Value("${onecard.security.callers.capability-manage:}") List<String> capabilityManagers,
            @Value("${onecard.security.callers.access-snapshot-manage:}") List<String> accessSnapshotCallers,
            @Value("${onecard.security.callers.signing-key-rotation-manage:}")
                            List<String> signingKeyRotationCallers,
            @Value("${onecard.security.callers.registry-read:}") List<String> registryReaders) throws Exception {
        var authenticationEntryPoint = ServletSecurityErrorHandlers.authenticationEntryPoint(
                "onecard-device-service", jsonMapper);
        var accessDeniedHandler = ServletSecurityErrorHandlers.accessDeniedHandler(
                "onecard-device-service", jsonMapper);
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
                    if (registryEnabled && capabilityManagementEnabled) {
                        authorize.requestMatchers(HttpMethod.PUT,
                                        "/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/access-capability")
                                .access(deviceManagerPermission("onecard.device.access-capability.manage",
                                        capabilityManagers, browserAdminTenantId));
                    }
                    if (registryEnabled) {
                        authorize.requestMatchers(HttpMethod.GET,
                                        "/api/device/management/v1/tenants/{tenantId}/devices",
                                        "/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/commands/{commandId}",
                                        "/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/commands/{commandId}/deliveries")
                                .access(deviceManagerPermission("onecard.device.registry.manage", registryManagers,
                                        browserAdminTenantId));
                        authorize.requestMatchers(HttpMethod.POST,
                                        "/api/device/management/v1/tenants/{tenantId}/devices")
                                .access(deviceManagerPermission("onecard.device.registry.manage", registryManagers,
                                        browserAdminTenantId));
                        authorize.requestMatchers(HttpMethod.GET,
                                        "/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}",
                                        "/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/connection",
                                        "/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/audit-events",
                                        "/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/shadow",
                                        "/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/cards/{cardId}/offline-policy")
                                .access(deviceManagerPermission("onecard.device.registry.manage", registryManagers,
                                        browserAdminTenantId));
                        authorize.requestMatchers(HttpMethod.POST,
                                        "/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/suspend",
                                        "/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/resume",
                                        "/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/revoke",
                                        "/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/certificate-rotation",
                                        "/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/commands/{commandId}/cancel")
                                .access(deviceManagerPermission("onecard.device.registry.manage", registryManagers,
                                        browserAdminTenantId));
                        authorize.requestMatchers(HttpMethod.POST,
                                        "/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/commands")
                                .access(deviceManagerPermission("onecard.device.registry.manage", registryManagers,
                                        browserAdminTenantId));
                        authorize.requestMatchers(HttpMethod.PUT,
                                        "/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/shadow/desired")
                                .access(deviceManagerPermission("onecard.device.registry.manage", registryManagers,
                                        browserAdminTenantId));
                        authorize.requestMatchers(HttpMethod.PUT,
                                        "/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/cards/{cardId}/offline-policy")
                                .access(deviceManagerPermission("onecard.device.registry.manage", registryManagers,
                                        browserAdminTenantId));
                        if (outboxEnabled) {
                            authorize.requestMatchers(HttpMethod.POST,
                                            "/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/outbox/{eventId}/replays")
                                    .access(deviceManagerPermission("onecard.device.registry.manage", registryManagers,
                                            browserAdminTenantId));
                        }
                    }
                    if (internalReadEnabled) {
                        authorize.requestMatchers(HttpMethod.GET,
                                        "/api/device/internal/v1/tenants/{tenantId}/devices/{terminalId}",
                                        "/api/device/internal/v1/tenants/{tenantId}/devices/{terminalId}/access-capability")
                                .access(servicePermission("onecard.device.registry.read", registryReaders));
                    }
                    if (registryEnabled && accessSnapshotEnabled) {
                        authorize.requestMatchers(HttpMethod.POST,
                                        "/api/device/internal/v1/tenants/{tenantId}/devices/{terminalId}/access-snapshot-commands")
                                .access(servicePermission("onecard.device.access-snapshot.manage", accessSnapshotCallers));
                        authorize.requestMatchers(HttpMethod.GET,
                                        "/api/device/internal/v1/tenants/{tenantId}/devices/{terminalId}/access-snapshot-commands/{commandId}")
                                .access(servicePermission("onecard.device.access-snapshot.manage", accessSnapshotCallers));
                    }
                    if (registryEnabled && signingKeyRotationEnabled) {
                        authorize.requestMatchers(HttpMethod.POST,
                                        "/api/device/internal/v1/tenants/{tenantId}/devices/{terminalId}/signing-key-rotation-commands")
                                .access(servicePermission("onecard.device.signing-key-rotation.manage",
                                        signingKeyRotationCallers));
                        authorize.requestMatchers(HttpMethod.GET,
                                        "/api/device/internal/v1/tenants/{tenantId}/devices/{terminalId}/signing-key-rotation-commands/{commandId}")
                                .access(servicePermission("onecard.device.signing-key-rotation.manage",
                                        signingKeyRotationCallers));
                    }
                    if (protocolEnabled) {
                        authorize.requestMatchers(HttpMethod.GET,
                                        "/api/device/v1/tenants/{tenantId}/devices/{terminalId}/commands",
                                        "/api/device/v1/tenants/{tenantId}/devices/{terminalId}/cards/{cardId}/offline-policy",
                                        "/api/device/v1/tenants/{tenantId}/devices/{terminalId}/transactions/{messageId}/status")
                                .permitAll();
                        authorize.requestMatchers(HttpMethod.POST,
                                        "/api/device/v1/tenants/{tenantId}/devices/{terminalId}/events",
                                        "/api/device/v1/tenants/{tenantId}/devices/{terminalId}/debits",
                                        "/api/device/v1/tenants/{tenantId}/devices/{terminalId}/activation",
                                        "/api/device/v1/tenants/{tenantId}/devices/{terminalId}/heartbeat",
                                        "/api/device/v1/tenants/{tenantId}/devices/{terminalId}/shadow/reports",
                                        "/api/device/v1/tenants/{tenantId}/devices/{terminalId}/reconciliations/reservations",
                                        "/api/device/v1/tenants/{tenantId}/devices/{terminalId}/commands/poll",
                                        "/api/device/v1/tenants/{tenantId}/devices/{terminalId}/commands/{commandId}/acknowledgements")
                                .permitAll();
                    }
                    authorize.anyRequest().denyAll();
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
            String tokenTenant = jwtAuthentication.getToken().getClaimAsString("tenant_id");
            String requestedTenant = context.getVariables().get("tenantId");
            boolean callerAllowed = caller != null && allowedCallers.contains(caller);
            boolean tenantAllowed = requestedTenant != null && requestedTenant.equals(tokenTenant);
            return new AuthorizationDecision(hasScope && callerAllowed && tenantAllowed);
        };
    }

    private static AuthorizationManager<RequestAuthorizationContext> deviceManagerPermission(
            String requiredScope, List<String> allowedCallers, String browserAdminTenantId) {
        return (authentication, context) -> {
            var current = authentication.get();
            String requestedTenant = context.getVariables().get("tenantId");
            boolean browserAdmin = browserAdminTenantId != null && !browserAdminTenantId.isBlank()
                    && browserAdminTenantId.equals(requestedTenant) && isBrowserAdmin(current);
            if (browserAdmin) return new AuthorizationDecision(true);
            if (!(current instanceof JwtAuthenticationToken jwtAuthentication)) {
                return new AuthorizationDecision(false);
            }
            boolean hasScope = current.getAuthorities().stream()
                    .anyMatch(authority -> authority.getAuthority().equals("SCOPE_" + requiredScope));
            String caller = jwtAuthentication.getToken().getClaimAsString("azp");
            String tokenTenant = jwtAuthentication.getToken().getClaimAsString("tenant_id");
            boolean callerAllowed = caller != null && allowedCallers.contains(caller);
            return new AuthorizationDecision(hasScope && callerAllowed && requestedTenant != null
                    && requestedTenant.equals(tokenTenant));
        };
    }

    private static boolean hasRealmRole(org.springframework.security.core.Authentication authentication,
            String requiredRole) {
        if (!(authentication instanceof JwtAuthenticationToken token)) return false;
        Object realmAccessClaim = token.getToken().getClaims().get("realm_access");
        if (!(realmAccessClaim instanceof java.util.Map<?, ?> realmAccess)) return false;
        Object rolesClaim = realmAccess.get("roles");
        return rolesClaim instanceof java.util.Collection<?> roles && roles.contains(requiredRole);
    }

    private static boolean isBrowserAdmin(org.springframework.security.core.Authentication authentication) {
        return hasRealmRole(authentication, "onecard-admin") || hasRealmRole(authentication, "onecard-access-admin");
    }
}
