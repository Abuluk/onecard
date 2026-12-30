package com.onecard.gateway.config;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.handler.TracingObservationHandler.TracingContext;
import io.micrometer.tracing.propagation.Propagator;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.config.MeterFilter;
import java.net.InetSocketAddress;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.convert.converter.Converter;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.observation.ServerRequestObservationContext;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.ServerWebExchange;
import tools.jackson.databind.json.JsonMapper;
import reactor.core.publisher.Mono;

@Configuration
@EnableWebFluxSecurity
public class GatewaySecurityConfiguration {

    private static final Logger SECURITY_AUDIT = LoggerFactory.getLogger("com.onecard.security.audit");

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    SecurityWebFilterChain publicDocumentationSecurityFilterChain(
            ServerHttpSecurity http,
            @Value("${onecard.gateway.docs.public:false}") boolean publicDocsEnabled,
            Environment environment) {
        ServerWebExchangeMatcher documentationMatcher = exchange -> {
            String path = exchange.getRequest().getPath().pathWithinApplication().value();
            if (!publicDocsEnabled || !environment.acceptsProfiles(Profiles.of("dev"))
                    || !HttpMethod.GET.equals(exchange.getRequest().getMethod())) {
                return ServerWebExchangeMatcher.MatchResult.notMatch();
            }
            boolean documentationPath = path.equals("/doc.html")
                    || path.equals("/favicon.ico")
                    || path.startsWith("/webjars/")
                    || path.equals("/v3/api-docs/swagger-config")
                    || path.startsWith("/openapi/");
            return documentationPath
                    ? ServerWebExchangeMatcher.MatchResult.match()
                    : ServerWebExchangeMatcher.MatchResult.notMatch();
        };
        return http.securityMatcher(documentationMatcher)
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .authorizeExchange(authorize -> authorize.anyExchange().permitAll())
                .build();
    }

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE + 2)
    WebFilter traceparentResponseFilter(Propagator propagator) {
        return (exchange, chain) -> {
            Span currentSpan = ServerRequestObservationContext.findCurrent(exchange.getAttributes())
                    .map(observationContext -> observationContext.<TracingContext>get(TracingContext.class))
                    .map(TracingContext::getSpan)
                    .orElse(null);
            if (currentSpan != null) {
                propagator.inject(currentSpan.context(), exchange.getResponse(),
                        (response, key, value) -> response.getHeaders().set(key, value));
            }
            return chain.filter(exchange);
        };
    }

    @Bean
    MeterFilter approvedMetricFilter() {
        return MeterFilter.denyUnless(GatewaySecurityConfiguration::isApprovedMetric);
    }

    @Bean
    ReactiveJwtDecoder jwtDecoder(
            @Value("${onecard.security.issuer-uri}") String issuerUri,
            @Value("${onecard.security.audience}") String audience,
            @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwkSetUri) {
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder.withJwkSetUri(jwkSetUri).build();
        OAuth2TokenValidator<Jwt> audienceValidator = jwt -> jwt.getAudience().contains(audience)
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("invalid_token", "Required audience is missing", null));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuerUri), audienceValidator));
        return decoder;
    }

    @Bean
    Converter<Jwt, Mono<AbstractAuthenticationToken>> jwtAuthenticationConverter(
            @Value("${onecard.security.roles.user}") String userRole,
            @Value("${onecard.security.roles.admin}") String adminRole,
            @Value("${onecard.security.roles.auditor}") String auditorRole) {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> authorities(jwt, userRole, adminRole, auditorRole));
        return new ReactiveJwtAuthenticationConverterAdapter(converter);
    }

    @Bean
    @Order(0)
    SecurityWebFilterChain managementSecurityFilterChain(
            ServerHttpSecurity http,
            @Value("${management.server.port:9081}") int managementPort) {
        return http.securityMatcher(localPortMatcher(managementPort, true))
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .authorizeExchange(authorize -> authorize
                        .pathMatchers("/actuator/health", "/actuator/health/**", "/actuator/prometheus").permitAll()
                        .anyExchange().denyAll())
                .build();
    }

    @Bean
    @Order(1)
    SecurityWebFilterChain apiSecurityFilterChain(
            ServerHttpSecurity http,
            @Value("${management.server.port:9081}") int managementPort,
            @Value("${onecard.security.test-routes.enabled:false}") boolean testRoutePolicyConfigured,
            @Value("${onecard.gateway.review.enabled:false}") boolean reviewEnabled,
            Environment environment,
            ReactiveJwtDecoder jwtDecoder,
            Converter<Jwt, Mono<AbstractAuthenticationToken>> jwtAuthenticationConverter,
            JsonMapper jsonMapper) {
        ServerAuthenticationEntryPoint authenticationEntryPoint = (exchange, exception) -> {
            SECURITY_AUDIT.warn(
                    "security_event event=authentication_failed service=onecard-gateway method={} trace_id={}",
                    exchange.getRequest().getMethod(), GatewayExceptionHandler.traceId(exchange));
            return writeSecurityError(exchange, HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED",
                    "Authentication is required", jsonMapper);
        };
        ServerAccessDeniedHandler accessDeniedHandler = (exchange, exception) -> {
            SECURITY_AUDIT.warn("security_event event=access_denied service=onecard-gateway method={} trace_id={}",
                    exchange.getRequest().getMethod(), GatewayExceptionHandler.traceId(exchange));
            return writeSecurityError(exchange, HttpStatus.FORBIDDEN, "ACCESS_DENIED",
                    "Access is denied", jsonMapper);
        };
        return http.securityMatcher(localPortMatcher(managementPort, false))
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .authorizeExchange(authorize -> {
                    if (reviewEnabled) {
                        authorize.pathMatchers(HttpMethod.POST, "/api/account/reviews", "/api/account/reviews/compensations")
                                .hasRole("ONECARD_ADMIN");
                    }
                    authorize.pathMatchers("/api/account/reviews", "/api/account/reviews/**").denyAll();
                    if (testRouteAuthorizationEnabled(environment, testRoutePolicyConfigured)) {
                        authorize.pathMatchers("/api/payments/callback/**", "/api/payments/callbacks/**").denyAll()
                                .pathMatchers(HttpMethod.GET,
                                        "/api/account/**", "/api/transactions/**", "/api/payments/**",
                                        "/api/notifications/**")
                                .hasAnyRole("ONECARD_USER", "ONECARD_ADMIN", "ONECARD_AUDITOR")
                                .pathMatchers(HttpMethod.POST,
                                        "/api/account/**", "/api/transactions/**", "/api/payments/**")
                                .hasAnyRole("ONECARD_USER", "ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.POST, "/api/notifications/**").hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.GET, "/api/clearing/**")
                                .hasAnyRole("ONECARD_ADMIN", "ONECARD_AUDITOR")
                                .pathMatchers(HttpMethod.POST, "/api/clearing/**").hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.PUT, "/api/clearing/**").hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.PATCH, "/api/clearing/**").hasRole("ONECARD_ADMIN")
                                .anyExchange().denyAll();
                    } else {
                        authorize.pathMatchers(HttpMethod.GET, "/api/risk/v1/me/limits")
                                .hasRole("ONECARD_USER")
                                .pathMatchers(HttpMethod.GET, "/api/risk/v1/admin/rules", "/api/risk/v1/admin/blacklist")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.POST, "/api/risk/v1/admin/rules",
                                        "/api/risk/v1/admin/rules/drafts", "/api/risk/v1/admin/rules/*/activate",
                                        "/api/risk/v1/admin/rules/*/rollback", "/api/risk/v1/admin/blacklist",
                                        "/api/risk/v1/admin/blacklist/*/revoke")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.GET, "/api/account/v1/me/balance", "/api/account/v1/me/closure-preview")
                                .hasRole("ONECARD_USER")
                                .pathMatchers(HttpMethod.GET,
                                        "/api/account/v1/admin/accounts",
                                        "/api/account/v1/admin/accounts/*",
                                        "/api/account/v1/admin/accounts/*/cards",
                                        "/api/account/v1/admin/accounts/*/closure-preview",
                                        "/api/account/v1/admin/service-requests",
                                        "/api/account/v1/admin/service-requests/*/actions",
                                        "/api/account/v1/admin/summary",
                                        "/api/account/v1/admin/identity-provisioning",
                                        "/api/account/v1/admin/audit-records",
                                        "/api/account/v1/admin/subsidies",
                                        "/api/account/v1/admin/subsidies/**")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.GET, "/api/account/v1/me/service-requests", "/api/account/v1/me/closure")
                                .hasRole("ONECARD_USER")
                                .pathMatchers(HttpMethod.GET, "/api/account/v1/me/cards")
                                .hasRole("ONECARD_USER")
                                .pathMatchers(HttpMethod.POST,
                                        "/api/account/v1/admin/accounts",
                                        "/api/account/v1/admin/subsidies",
                                        "/api/account/v1/admin/subsidies/**")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.POST, "/api/account/v1/me/service-requests", "/api/account/v1/me/closure")
                                .hasRole("ONECARD_USER")
                                .pathMatchers(HttpMethod.PATCH, "/api/account/v1/me/cards/*/status")
                                .hasRole("ONECARD_USER")
                                .pathMatchers(HttpMethod.POST, "/api/account/v1/admin/accounts/*/cards",
                                        "/api/account/v1/admin/service-requests/*/actions")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.POST,
                                        "/api/account/v1/admin/accounts/*/reservations",
                                        "/api/account/v1/admin/reservations/*/releases")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.PATCH, "/api/account/v1/admin/accounts/*/status")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.GET, "/api/transactions/v1/me/transactions")
                                .hasRole("ONECARD_USER")
                                .pathMatchers(HttpMethod.GET,
                                        "/api/transactions/v1/me/vouchers",
                                        "/api/transactions/v1/me/vouchers/campaigns",
                                        "/api/transactions/v1/me/vouchers/redemptions")
                                .hasRole("ONECARD_USER")
                                .pathMatchers(HttpMethod.POST, "/api/transactions/v1/me/vouchers/campaigns/*/claims")
                                .hasRole("ONECARD_USER")
                                .pathMatchers(HttpMethod.GET, "/api/transactions/v1/admin/transactions",
                                        "/api/transactions/v1/admin/summary",
                                        "/api/transactions/v1/admin/discounts",
                                        "/api/transactions/v1/admin/vouchers/campaigns",
                                        "/api/transactions/v1/admin/vouchers/approvals",
                                        "/api/transactions/v1/admin/vouchers/redemptions")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.POST,
                                        "/api/transactions/v1/admin/discounts",
                                        "/api/transactions/v1/admin/discounts/drafts",
                                        "/api/transactions/v1/admin/discounts/*/retire",
                                        "/api/transactions/v1/admin/vouchers/campaigns",
                                        "/api/transactions/v1/admin/vouchers/approvals/*/decisions")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.PATCH, "/api/transactions/v1/admin/vouchers/campaigns/*/status",
                                        "/api/transactions/v1/admin/discounts/*/status")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.GET,
                                        "/api/clearing/v1/admin/merchants",
                                        "/api/clearing/v1/admin/merchants/*/terminals",
                                        "/api/clearing/v1/admin/merchants/audit-records",
                                        "/api/clearing/v1/admin/audit-records",
                                        "/api/clearing/v1/admin/voucher-settlements",
                                        "/api/clearing/v1/admin/voucher-settlements/*/items",
                                        "/api/clearing/v1/admin/voucher-settlements/*/payments")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.GET,
                                        "/api/clearing/v1/admin/reconciliation-batches",
                                        "/api/clearing/v1/admin/reconciliation-batches/*/differences",
                                        "/api/clearing/v1/admin/reconciliation-batches/*/differences/*/review",
                                        "/api/clearing/v1/admin/audit-records")
                                .hasAnyRole("ONECARD_ADMIN", "ONECARD_AUDITOR")
                                .pathMatchers(HttpMethod.POST, "/api/clearing/v1/admin/merchants")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.PUT, "/api/clearing/v1/admin/merchants/*/terminals")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.PATCH, "/api/clearing/v1/admin/merchants/*/status")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.POST,
                                        "/api/clearing/v1/admin/voucher-settlements",
                                        "/api/clearing/v1/admin/voucher-settlements/items/*/payments")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.POST,
                                        "/api/clearing/v1/admin/reconciliation-batches/*/differences/*/review")
                                .hasRole("ONECARD_AUDITOR")
                                .pathMatchers(HttpMethod.POST,
                                        "/api/clearing/v1/admin/reconciliation-batches/*/differences/*/approval")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.POST, "/api/transactions/v1/admin/transactions/*/reversals")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.GET,
                                        "/api/payments/v1/me/recharge-orders",
                                        "/api/payments/v1/me/recharge-orders/options",
                                        "/api/payments/v1/me/recharge-orders/refunds",
                                        "/api/payments/v1/me/recharge-orders/*")
                                .hasRole("ONECARD_USER")
                                .pathMatchers(HttpMethod.POST, "/api/payments/v1/me/recharge-orders")
                                .hasRole("ONECARD_USER")
                                .pathMatchers(HttpMethod.POST, "/api/payments/v1/me/recharge-orders/*/refresh")
                                .hasRole("ONECARD_USER")
                                .pathMatchers(HttpMethod.POST, "/api/payments/v1/me/recharge-orders/*/qr-code")
                                .hasRole("ONECARD_USER")
                                .pathMatchers(HttpMethod.GET, "/api/notifications/v1/me/preferences")
                                .hasRole("ONECARD_USER")
                                .pathMatchers(HttpMethod.PUT, "/api/notifications/v1/me/preferences")
                                .hasRole("ONECARD_USER")
                                .pathMatchers(HttpMethod.GET, "/api/payments/v1/admin/channels")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.GET,
                                        "/api/payments/v1/admin/refunds",
                                        "/api/payments/v1/admin/closure-refunds/*/quote",
                                        "/api/payments/v1/admin/payments",
                                        "/api/payments/v1/admin/recharge-orders",
                                        "/api/payments/v1/admin/summary",
                                        "/api/payments/v1/admin/audit-records")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.PUT, "/api/payments/v1/admin/channels/*")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.POST,
                                        "/api/payments/v1/admin/refunds",
                                        "/api/payments/v1/admin/closure-refunds",
                                        "/api/payments/v1/admin/refunds/*/refresh")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.GET,
                                        "/api/access/management/v1/tenants/*/doors",
                                        "/api/access/management/v1/tenants/*/door-policies",
                                        "/api/access/management/v1/tenants/*/door-policy-audit-records")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.PUT,
                                        "/api/access/management/v1/tenants/*/doors/*",
                                        "/api/access/management/v1/tenants/*/door-policies/*/*/*/publication",
                                        "/api/access/management/v1/tenants/*/door-policies/*/*/*/revocation")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.POST, "/api/access/management/v1/tenants/*/door-policies")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.POST,
                                        "/api/access/management/v1/tenants/*/doors/*/access-snapshot")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.GET,
                                        "/api/access/management/v1/tenants/*/access-snapshot-deliveries/*")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.POST,
                                        "/api/device/management/v1/tenants/*/devices")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.GET,
                                        "/api/device/management/v1/tenants/*/devices/*",
                                        "/api/device/management/v1/tenants/*/devices/*/connection",
                                        "/api/device/management/v1/tenants/*/devices/*/audit-events",
                                        "/api/device/management/v1/tenants/*/devices/*/shadow",
                                        "/api/device/management/v1/tenants/*/devices/*/cards/*/offline-policy",
                                        "/api/device/management/v1/tenants/*/devices/*/commands/*",
                                        "/api/device/management/v1/tenants/*/devices/*/commands/*/deliveries")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.PUT,
                                        "/api/device/management/v1/tenants/*/devices/*/access-capability",
                                        "/api/device/management/v1/tenants/*/devices/*/shadow/desired",
                                        "/api/device/management/v1/tenants/*/devices/*/cards/*/offline-policy")
                                .hasRole("ONECARD_ADMIN")
                                .pathMatchers(HttpMethod.POST,
                                        "/api/device/management/v1/tenants/*/devices/*/suspend",
                                        "/api/device/management/v1/tenants/*/devices/*/resume",
                                        "/api/device/management/v1/tenants/*/devices/*/revoke",
                                        "/api/device/management/v1/tenants/*/devices/*/certificate-rotation",
                                        "/api/device/management/v1/tenants/*/devices/*/commands",
                                        "/api/device/management/v1/tenants/*/devices/*/commands/*/cancel")
                                .hasRole("ONECARD_ADMIN")
                                .anyExchange().denyAll();
                    }
                })
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)))
                .build();
    }

    static boolean testRouteAuthorizationEnabled(Environment environment, boolean configured) {
        return configured && environment.acceptsProfiles(Profiles.of("test", "performance"));
    }

    private static Mono<Void> writeSecurityError(
            org.springframework.web.server.ServerWebExchange exchange,
            HttpStatus status,
            String code,
            String message,
            JsonMapper jsonMapper) {
        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        exchange.getResponse().getHeaders().setCacheControl("no-store");
        if (status == HttpStatus.UNAUTHORIZED) {
            exchange.getResponse().getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        byte[] body = jsonMapper.writeValueAsBytes(new SecurityErrorBody(code, message, null));
        return exchange.getResponse().writeWith(Mono.just(exchange.getResponse().bufferFactory().wrap(body)));
    }

    private record SecurityErrorBody(String code, String message, Object data) {
    }

    private static boolean isApprovedMetric(Meter.Id id) {
        String name = id.getName();
        return name.equals("http.server.requests")
                || name.equals("http.client.requests")
                || name.startsWith("jvm.")
                || name.startsWith("process.")
                || name.startsWith("system.cpu.")
                || name.startsWith("executor.");
    }

    private static Collection<GrantedAuthority> authorities(
            Jwt jwt, String userRole, String adminRole, String auditorRole) {
        Object realmAccessClaim = jwt.getClaims().get("realm_access");
        if (!(realmAccessClaim instanceof Map<?, ?> realmAccess)) {
            return List.of();
        }
        Object rolesClaim = realmAccess.get("roles");
        if (!(rolesClaim instanceof Collection<?> roles)) {
            return List.of();
        }
        return roles.stream()
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .map(role -> authority(role, userRole, adminRole, auditorRole))
                .filter(Objects::nonNull)
                .map(SimpleGrantedAuthority::new)
                .map(GrantedAuthority.class::cast)
                .toList();
    }

    private static String authority(String role, String userRole, String adminRole, String auditorRole) {
        if (role.equals(userRole)) {
            return "ROLE_ONECARD_USER";
        }
        if (role.equals(adminRole)) {
            return "ROLE_ONECARD_ADMIN";
        }
        if (role.equals(auditorRole)) {
            return "ROLE_ONECARD_AUDITOR";
        }
        return null;
    }

    private static ServerWebExchangeMatcher localPortMatcher(int managementPort, boolean management) {
        return exchange -> {
            InetSocketAddress localAddress = exchange.getRequest().getLocalAddress();
            boolean isManagementPort = localAddress != null && localAddress.getPort() == managementPort;
            return (isManagementPort == management)
                    ? ServerWebExchangeMatcher.MatchResult.match()
                    : ServerWebExchangeMatcher.MatchResult.notMatch();
        };
    }
}
