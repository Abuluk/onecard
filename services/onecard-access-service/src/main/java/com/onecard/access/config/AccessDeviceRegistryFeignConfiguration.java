package com.onecard.access.config;

import feign.RequestInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.util.StringUtils;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class AccessDeviceRegistryFeignConfiguration {

    private static final Pattern TENANT_PATH = Pattern.compile(
            "^/([^/]+)/devices/[^/]+(?:/access-capability|/access-snapshot-commands(?:/[0-9a-fA-F-]{36})?"
                    + "|/signing-key-rotation-commands(?:/[0-9a-fA-F-]{36})?)?$");

    @Bean
    RequestInterceptor deviceRegistryAccessTokenInterceptor(OAuth2AuthorizedClientManager clientManager,
            AccessDeviceRegistryProperties registryProperties) {
        return requestTemplate -> {
            Matcher tenantPath = TENANT_PATH.matcher(requestTemplate.path());
            if (!tenantPath.matches()) {
                throw new IllegalStateException("Device registry method path does not contain a tenant identifier");
            }
            String tenantId = tenantPath.group(1);
            String registrationId = registryProperties.requireClientRegistration(tenantId);
            var authorizedClient = clientManager.authorize(OAuth2AuthorizeRequest
                    .withClientRegistrationId(registrationId)
                    .principal("onecard-access-service:" + tenantId)
                    .build());
            if (authorizedClient == null || authorizedClient.getAccessToken() == null
                    || !StringUtils.hasText(authorizedClient.getAccessToken().getTokenValue())) {
                throw new IllegalStateException("Device registry service access token is unavailable");
            }
            requestTemplate.header("Authorization", "Bearer " + authorizedClient.getAccessToken().getTokenValue());
        };
    }
}
