package com.onecard.access.config;

import com.onecard.access.api.AccessDeviceEventRequestSignature;
import com.onecard.common.security.ServletSecurityErrorHandlers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

import java.time.Instant;
import java.util.List;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class AccessServiceSecurityConfiguration {

    private static final Logger LOGGER = LoggerFactory.getLogger(AccessServiceSecurityConfiguration.class);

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
            @Value("${onecard.access.door-policy.browser-admin.enabled:false}") boolean browserAdminEnabled,
            @Value("${onecard.access.door-policy.browser-admin.tenant-id:}") String browserAdminTenantId,
            @Value("${onecard.access.audit.query.enabled:false}") boolean auditQueryEnabled,
            @Value("${onecard.security.callers.access-audit-read:}") List<String> auditReaders,
            @Value("${onecard.access.audit.archive.enabled:false}") boolean auditArchiveEnabled,
            @Value("${onecard.security.callers.audit-archive-manage:}") List<String> auditArchiveManagers,
            @Value("${onecard.access.snapshot.management.enabled:false}") boolean snapshotManagementEnabled,
            @Value("${onecard.security.callers.access-snapshot-manage:}") List<String> snapshotManagers,
            @Value("${onecard.access.personnel-sync.enabled:false}") boolean personnelSyncEnabled,
            @Value("${onecard.access.device-event-ingestion.enabled:false}") boolean deviceEventIngestionEnabled,
            @Value("${onecard.access.device-event-ingestion.shared-secret:}") String deviceEventIngestionSharedSecret,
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
                        var policyManage = doorPolicyPermission(managementCallers, browserAdminEnabled,
                                browserAdminTenantId);
                        authorize.requestMatchers(HttpMethod.PUT,
                                        "/api/access/management/v1/tenants/{tenantId}/doors/{doorId}")
                                .access(policyManage);
                        authorize.requestMatchers(HttpMethod.GET,
                                        "/api/access/management/v1/tenants/{tenantId}/doors",
                                        "/api/access/management/v1/tenants/{tenantId}/doors/page",
                                        "/api/access/management/v1/tenants/{tenantId}/devices/*/doors",
                                        "/api/access/management/v1/tenants/{tenantId}/door-policies",
                                        "/api/access/management/v1/tenants/{tenantId}/door-policy-audit-records",
                                        "/api/access/management/v1/tenants/{tenantId}/overview",
                                        "/api/access/management/v1/tenants/{tenantId}/door-groups",
                                        "/api/access/management/v1/tenants/{tenantId}/door-groups/**",
                                        "/api/access/management/v1/tenants/{tenantId}/personnel",
                                        "/api/access/management/v1/tenants/{tenantId}/personnel/**")
                                .access(policyManage);
                        authorize.requestMatchers(HttpMethod.POST,
                                        "/api/access/management/v1/tenants/{tenantId}/door-groups",
                                        "/api/access/management/v1/tenants/{tenantId}/doors/*/retirement",
                                        "/api/access/management/v1/tenants/{tenantId}/door-groups/*/retirement",
                                        "/api/access/management/v1/tenants/{tenantId}/door-groups/*/members",
                                        "/api/access/management/v1/tenants/{tenantId}/personnel",
                                        "/api/access/management/v1/tenants/{tenantId}/personnel/*/cards")
                                .access(policyManage);
                        authorize.requestMatchers(HttpMethod.PUT,
                                        "/api/access/management/v1/tenants/{tenantId}/door-groups/*",
                                        "/api/access/management/v1/tenants/{tenantId}/door-groups/*/doors",
                                        "/api/access/management/v1/tenants/{tenantId}/personnel/*",
                                        "/api/access/management/v1/tenants/{tenantId}/personnel/*/cards/*")
                                .access(policyManage);
                        authorize.requestMatchers(HttpMethod.PATCH,
                                        "/api/access/management/v1/tenants/{tenantId}/personnel/*/status",
                                        "/api/access/management/v1/tenants/{tenantId}/personnel/*/cards/*/status")
                                .access(policyManage);
                        authorize.requestMatchers(HttpMethod.DELETE,
                                        "/api/access/management/v1/tenants/{tenantId}/door-groups/*/members/*")
                                .access(policyManage);
                        authorize.requestMatchers(HttpMethod.POST,
                                        "/api/access/management/v1/tenants/{tenantId}/door-policies")
                                .access(policyManage);
                        authorize.requestMatchers(HttpMethod.PUT,
                                        "/api/access/management/v1/tenants/{tenantId}/door-policies/{doorType}/{securityZone}/{policyVersion}/publication",
                                        "/api/access/management/v1/tenants/{tenantId}/door-policies/{doorType}/{securityZone}/{policyVersion}/revocation")
                                .access(policyManage);
                    }
                    if (snapshotManagementEnabled) {
                        authorize.requestMatchers(HttpMethod.POST,
                                        "/api/access/management/v1/tenants/{tenantId}/doors/{doorId}/access-snapshot")
                                .access(browserAdminOrServicePermission("onecard.access.snapshot.manage",
                                        snapshotManagers, browserAdminEnabled, browserAdminTenantId));
                        authorize.requestMatchers(HttpMethod.GET,
                                        "/api/access/management/v1/tenants/{tenantId}/access-snapshot-deliveries/{deliveryId}")
                                .access(browserAdminOrServicePermission("onecard.access.snapshot.manage",
                                        snapshotManagers, browserAdminEnabled, browserAdminTenantId));
                    }
                    if (personnelSyncEnabled) {
                        authorize.requestMatchers(HttpMethod.POST,
                                        "/api/access/internal/v1/tenants/{tenantId}/personnel-events")
                                .access(servicePermission("onecard.access.personnel-sync.write", personnelSyncCallers));
                    }
                    if (deviceEventIngestionEnabled) {
                        authorize.requestMatchers(HttpMethod.POST,
                                        "/api/access/internal/v1/tenants/{tenantId}/device-events")
                                .access(deviceEventIngestionPermission(deviceEventIngestionSharedSecret));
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
                                .access(browserAdminOrServicePermission("onecard.access.audit.read", auditReaders,
                                        browserAdminEnabled, browserAdminTenantId));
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

    private static AuthorizationManager<RequestAuthorizationContext> deviceEventIngestionPermission(String secret) {
        return (authentication, context) -> {
            var request = context.getRequest();
            String failureReason = AccessDeviceEventRequestSignature.failureReason(secret,
                    request.getHeader("X-OneCard-Access-Event-Timestamp"), request.getMethod(),
                    request.getRequestURI(), request.getHeader("X-OneCard-Access-Event-Digest"),
                    request.getHeader("X-OneCard-Access-Event-Signature"), Instant.now());
            if (failureReason != null) {
                LOGGER.warn("Device access event request signature rejected reason={} path={}", failureReason,
                        request.getRequestURI());
            }
            return new AuthorizationDecision(failureReason == null);
        };
    }

    private static AuthorizationManager<RequestAuthorizationContext> doorPolicyPermission(List<String> allowedCallers,
            boolean browserAdminEnabled, String browserAdminTenantId) {
        return (authentication, context) -> {
            var current = authentication.get();
            String pathTenant = context.getVariables().get("tenantId");
            boolean browserAdmin = browserAdminEnabled && browserAdminTenantId != null
                    && browserAdminTenantId.equals(pathTenant) && isBrowserAdmin(current);
            if (browserAdmin) return new AuthorizationDecision(true);
            if (!(current instanceof JwtAuthenticationToken token)) return new AuthorizationDecision(false);
            boolean hasScope = current.getAuthorities().stream()
                    .anyMatch(authority -> authority.getAuthority().equals("SCOPE_onecard.access.door-policy.manage"));
            String caller = token.getToken().getClaimAsString("azp");
            String tokenTenant = token.getToken().getClaimAsString("tenant_id");
            boolean callerAllowed = caller != null && allowedCallers.contains(caller);
            boolean tenantMatches = pathTenant != null && pathTenant.equals(tokenTenant);
            return new AuthorizationDecision(hasScope && callerAllowed && tenantMatches);
        };
    }

    private static AuthorizationManager<RequestAuthorizationContext> browserAdminOrServicePermission(
            String requiredScope, List<String> allowedCallers, boolean browserAdminEnabled,
            String browserAdminTenantId) {
        return (authentication, context) -> {
            var current = authentication.get();
            String pathTenant = context.getVariables().get("tenantId");
            boolean browserAdmin = browserAdminEnabled && browserAdminTenantId != null
                    && browserAdminTenantId.equals(pathTenant) && isBrowserAdmin(current);
            if (browserAdmin) return new AuthorizationDecision(true);
            if (!(current instanceof JwtAuthenticationToken token)) return new AuthorizationDecision(false);
            boolean hasScope = current.getAuthorities().stream()
                    .anyMatch(authority -> authority.getAuthority().equals("SCOPE_" + requiredScope));
            String caller = token.getToken().getClaimAsString("azp");
            String tokenTenant = token.getToken().getClaimAsString("tenant_id");
            boolean callerAllowed = caller != null && allowedCallers.contains(caller);
            return new AuthorizationDecision(hasScope && callerAllowed && pathTenant != null
                    && pathTenant.equals(tokenTenant));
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
