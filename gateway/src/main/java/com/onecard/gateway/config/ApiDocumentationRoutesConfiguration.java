package com.onecard.gateway.config;

import java.util.Map;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
@Profile("dev")
class ApiDocumentationRoutesConfiguration {

    private static final Map<String, String> SERVICES = Map.of(
            "account", "onecard-account-service",
            "transaction", "onecard-transaction-service",
            "payment-adapter", "onecard-payment-adapter-service",
            "clearing", "onecard-clearing-service",
            "risk", "onecard-risk-service",
            "access", "onecard-access-service",
            "device", "onecard-device-service",
            "notification", "onecard-notification-service");

    @Bean
    RouteLocator apiDocumentationRoutes(RouteLocatorBuilder builder) {
        RouteLocatorBuilder.Builder routes = builder.routes();
        SERVICES.forEach((service, serviceName) -> routes.route("openapi-" + service, route -> route
                .path("/openapi/" + service + "/v3/api-docs")
                .filters(filters -> filters.stripPrefix(2))
                .uri("lb://" + serviceName)));
        return routes.build();
    }
}
