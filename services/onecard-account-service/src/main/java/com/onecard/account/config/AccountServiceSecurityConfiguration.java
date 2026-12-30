package com.onecard.account.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.config.Customizer;
import org.springframework.http.HttpMethod;
import com.onecard.common.security.ServletSecurityErrorHandlers;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.json.JsonMapper;
import java.util.List;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class AccountServiceSecurityConfiguration {

    @Bean
    JwtDecoder jwtDecoder(
            @Value("${onecard.security.issuer-uri}") String issuerUri,
            @Value("${onecard.security.audience}") String audience,
            @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwkSetUri) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        OAuth2TokenValidator<Jwt> audienceValidator = jwt ->
                (jwt.getAudience().contains(audience) || jwt.getAudience().contains("onecard-api"))
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("invalid_token", "Required audience is missing", null));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuerUri), audienceValidator));
        return decoder;
    }

    @Bean
    SecurityFilterChain accountServiceSecurityFilterChain(
            HttpSecurity http,
            JsonMapper jsonMapper,
            @Value("${onecard.dev.config-probe.enabled:false}") boolean configProbeEnabled,
            @Value("${onecard.dev.service-auth-probe.enabled:false}") boolean serviceAuthProbeEnabled,
            @Value("#{'${onecard.security.callers.balance-read:onecard-transaction-to-account,onecard-risk-to-account}'.split(',')}") List<String> balanceReadCallers,
            @Value("#{'${onecard.security.callers.reconciliation-read:onecard-clearing-to-account}'.split(',')}") List<String> reconciliationReadCallers,
            @Value("#{'${onecard.security.callers.card-manage:}'.split(',')}") List<String> cardManageCallers,
            @Value("#{'${onecard.security.callers.funds-credit:onecard-payment-adapter-to-account}'.split(',')}") List<String> fundsCreditCallers,
            @Value("#{'${onecard.security.callers.funds-debit:onecard-transaction-to-account}'.split(',')}") List<String> fundsDebitCallers,
            @Value("#{'${onecard.security.callers.funds-reverse:onecard-transaction-to-account,onecard-payment-adapter-to-account}'.split(',')}") List<String> fundsReverseCallers,
            @Value("#{'${onecard.security.callers.reserve-manage:onecard-transaction-to-account,onecard-device-to-account}'.split(',')}") List<String> reserveManageCallers,
            @Value("${onecard.account.review.enabled:false}") boolean reviewEnabled,
            @Value("#{'${onecard.account.review.allowed-clients:}'.split(',')}") List<String> reviewClients,
            @Value("${onecard.account.review.admin-role:onecard-admin}") String reviewRole,
            Environment environment) throws Exception {
        var authenticationEntryPoint = ServletSecurityErrorHandlers.authenticationEntryPoint(
                "onecard-account-service", jsonMapper);
        var accessDeniedHandler = ServletSecurityErrorHandlers.accessDeniedHandler(
                "onecard-account-service", jsonMapper);
        boolean devConfigProbeEnabled = configProbeEnabled && environment.acceptsProfiles(Profiles.of("dev"));
        boolean devServiceAuthProbeEnabled = serviceAuthProbeEnabled && environment.acceptsProfiles(Profiles.of("dev"));
        return http.csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .authorizeHttpRequests(authorize -> {
                    if (reviewEnabled) {
                        var reviewAuthorization = new ReviewUserAuthorization(reviewClients, reviewRole);
                        authorize.requestMatchers(HttpMethod.POST, "/api/account/reviews")
                                .access((authentication, context) ->
                                        new AuthorizationDecision(reviewAuthorization.isAllowed(authentication.get())));
                        var compensation = new ReviewUserAuthorization(reviewClients, reviewRole, "onecard.account.compensate");
                        authorize.requestMatchers(HttpMethod.POST, "/api/account/reviews/compensations")
                                .access((authentication, context) -> new AuthorizationDecision(compensation.isAllowed(authentication.get())));
                    }
                    authorize.requestMatchers(HttpMethod.GET,
                            "/actuator/health", "/actuator/health/**", "/actuator/info", "/actuator/prometheus")
                            .permitAll();
                    authorize.requestMatchers(HttpMethod.GET, "/v3/api-docs/**").permitAll();
                    authorize.requestMatchers("/actuator/**").denyAll();
                    if (devConfigProbeEnabled) {
                        authorize.requestMatchers(HttpMethod.GET, "/internal/dev/config-probe").permitAll();
                    }
                    if (devServiceAuthProbeEnabled) {
                        authorize.requestMatchers(HttpMethod.GET, "/internal/dev/service-auth-probe")
                                .access(servicePermission("onecard.account.balance.read", balanceReadCallers));
                    }
                    authorize.requestMatchers(HttpMethod.GET, "/api/account/v1/me/balance", "/api/account/v1/me/closure-preview")
                            .access((authentication, context) -> new AuthorizationDecision(
                                    hasRealmRole(authentication.get(), "onecard-user")));
                    authorize.requestMatchers(HttpMethod.GET, "/api/account/v1/me/service-requests",
                            "/api/account/v1/me/closure")
                            .access((authentication, context) -> new AuthorizationDecision(
                                    hasRealmRole(authentication.get(), "onecard-user")));
                    authorize.requestMatchers(HttpMethod.GET, "/api/account/v1/me/cards")
                            .access((authentication, context) -> new AuthorizationDecision(
                                    hasRealmRole(authentication.get(), "onecard-user")));
                    authorize.requestMatchers(HttpMethod.POST, "/api/account/v1/me/service-requests",
                            "/api/account/v1/me/closure")
                            .access((authentication, context) -> new AuthorizationDecision(
                                    hasRealmRole(authentication.get(), "onecard-user")));
                    authorize.requestMatchers(HttpMethod.PATCH, "/api/account/v1/me/cards/*/status")
                            .access((authentication, context) -> new AuthorizationDecision(
                                    hasRealmRole(authentication.get(), "onecard-user")));
                    authorize.requestMatchers(HttpMethod.GET, "/api/account/v1/admin/subsidies",
                                    "/api/account/v1/admin/subsidies/**")
                            .access((authentication, context) -> new AuthorizationDecision(
                                    hasRealmRole(authentication.get(), "onecard-admin")));
                    authorize.requestMatchers(HttpMethod.POST, "/api/account/v1/admin/subsidies",
                                    "/api/account/v1/admin/subsidies/**")
                            .access((authentication, context) -> new AuthorizationDecision(
                                    hasRealmRole(authentication.get(), "onecard-admin")));
                    authorize.requestMatchers(HttpMethod.GET,
                                    "/api/account/v1/admin/accounts",
                                    "/api/account/v1/admin/accounts/*",
                                    "/api/account/v1/admin/accounts/*/cards",
                                    "/api/account/v1/admin/accounts/*/closure-preview",
                                    "/api/account/v1/admin/service-requests",
                                    "/api/account/v1/admin/service-requests/*/actions",
                                    "/api/account/v1/admin/summary",
                                    "/api/account/v1/admin/identity-provisioning",
                                    "/api/account/v1/admin/audit-records")
                            .access((authentication, context) -> new AuthorizationDecision(
                                    hasRealmRole(authentication.get(), "onecard-admin")));
                    authorize.requestMatchers(HttpMethod.POST, "/api/account/v1/admin/accounts")
                            .access((authentication, context) -> new AuthorizationDecision(
                                    hasRealmRole(authentication.get(), "onecard-admin")));
                    authorize.requestMatchers(HttpMethod.POST, "/api/account/v1/admin/accounts/*/cards",
                                    "/api/account/v1/admin/service-requests/*/actions")
                            .access((authentication, context) -> new AuthorizationDecision(
                                    hasRealmRole(authentication.get(), "onecard-admin")));
                    authorize.requestMatchers(HttpMethod.POST,
                                    "/api/account/v1/admin/accounts/*/reservations",
                                    "/api/account/v1/admin/reservations/*/releases")
                            .access((authentication, context) -> new AuthorizationDecision(
                                    hasRealmRole(authentication.get(), "onecard-admin")));
                    authorize.requestMatchers(HttpMethod.PATCH, "/api/account/v1/admin/accounts/*/status")
                            .access((authentication, context) -> new AuthorizationDecision(
                                    hasRealmRole(authentication.get(), "onecard-admin")));
                    if (environment.acceptsProfiles(Profiles.of("test"))) {
                        authorize.requestMatchers("/test/**").hasAuthority("SCOPE_onecard.account.test");
                    }
                    authorize.requestMatchers(HttpMethod.GET,
                                    "/api/account/internal/v1/reconciliation/journals")
                            .access(servicePermission("onecard.account.reconciliation.read", reconciliationReadCallers));
                    authorize.requestMatchers(HttpMethod.GET, "/api/account/internal/v1/accounts/*/posted-spending")
                            .access(servicePermission("onecard.account.balance.read", fundsDebitCallers));
                    authorize.requestMatchers(HttpMethod.GET,
                                    "/api/account/internal/v1/accounts/*",
                                    "/api/account/internal/v1/accounts/*/balance",
                                    "/api/account/internal/v1/cards/*",
                                    "/api/account/internal/v1/operations/*")
                            .access(servicePermission("onecard.account.balance.read", balanceReadCallers));
                    authorize.requestMatchers(HttpMethod.GET, "/api/account/internal/v1/reservations/*")
                            .access(servicePermission("onecard.account.reserve.manage", reserveManageCallers));
                    authorize.requestMatchers(HttpMethod.POST,
                                    "/api/account/internal/v1/accounts",
                                    "/api/account/internal/v1/cards")
                            .access(servicePermission("onecard.account.card.manage", cardManageCallers));
                    authorize.requestMatchers(HttpMethod.PATCH,
                                    "/api/account/internal/v1/accounts/*/status",
                                    "/api/account/internal/v1/cards/*/status")
                            .access(servicePermission("onecard.account.card.manage", cardManageCallers));
                    authorize.requestMatchers(HttpMethod.PUT, "/api/account/internal/v1/accounts/*/cards/*")
                            .access(servicePermission("onecard.account.card.manage", cardManageCallers));
                    authorize.requestMatchers(HttpMethod.DELETE, "/api/account/internal/v1/accounts/*/cards/*")
                            .access(servicePermission("onecard.account.card.manage", cardManageCallers));
                    authorize.requestMatchers(HttpMethod.POST, "/api/account/internal/v1/funds/credits")
                            .access(servicePermission("onecard.account.funds.credit", fundsCreditCallers));
                    authorize.requestMatchers(HttpMethod.POST, "/api/account/internal/v1/funds/debits",
                                    "/api/account/internal/v1/funds/debit-commands")
                            .access(servicePermission("onecard.account.funds.debit", fundsDebitCallers));
                    authorize.requestMatchers(HttpMethod.GET, "/api/account/internal/v1/funds/debit-commands/*")
                            .access(servicePermission("onecard.account.funds.debit", fundsDebitCallers));
                    authorize.requestMatchers(HttpMethod.POST, "/api/account/internal/v1/funds/reversals")
                            .access(servicePermission("onecard.account.funds.reverse", fundsReverseCallers));
                    authorize.requestMatchers(HttpMethod.POST, "/api/account/internal/v1/funds/credit-reversals")
                            .access(servicePermission("onecard.account.funds.reverse", fundsReverseCallers));
                    authorize.requestMatchers(HttpMethod.GET, "/api/account/internal/v1/accounts/*/closure-refunds/*/limit")
                            .access(servicePermission("onecard.account.funds.reverse", fundsCreditCallers));
                    authorize.requestMatchers(HttpMethod.POST, "/api/account/internal/v1/accounts/*/closure-refund-holds")
                            .access(servicePermission("onecard.account.funds.reverse", fundsCreditCallers));
                    authorize.requestMatchers(HttpMethod.DELETE, "/api/account/internal/v1/accounts/*/closure-refund-holds/*")
                            .access(servicePermission("onecard.account.funds.reverse", fundsCreditCallers));
                    authorize.requestMatchers(HttpMethod.POST,
                                    "/api/account/internal/v1/reservations",
                                    "/api/account/internal/v1/reservations/*/settlements",
                                    "/api/account/internal/v1/reservations/*/releases")
                            .access(servicePermission("onecard.account.reserve.manage", reserveManageCallers));
                    authorize.requestMatchers("/api/account/internal/v1/**").denyAll();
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
            boolean callerAllowed = caller != null && allowedCallers.contains(caller);
            return new AuthorizationDecision(hasScope && callerAllowed);
        };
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
