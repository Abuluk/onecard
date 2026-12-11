package com.onecard.access.config;

import com.onecard.device.api.DeviceRegistryApi;
import com.onecard.device.api.DeviceAccessSnapshotApi;
import com.onecard.device.api.DeviceSigningKeyRotationApi;
import feign.RequestTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.client.registration.ClientRegistration;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccessDeviceRegistryFeignConfigurationTest {

    @Test
    void requestsTenantSpecificServiceTokensForTenantBoundDeviceCalls() {
        List<OAuth2AuthorizeRequest> requests = new ArrayList<>();
        AccessDeviceRegistryProperties properties = new AccessDeviceRegistryProperties();
        properties.setClientRegistrationByTenant(Map.of("school-a", "device-school-a",
                "school-b", "device-school-b"));
        var interceptor = new AccessDeviceRegistryFeignConfiguration()
                .deviceRegistryAccessTokenInterceptor(request -> {
                    requests.add(request);
                    return authorizedClient(request);
                }, properties);

        RequestTemplate schoolA = capabilityRequest("school-a");
        RequestTemplate schoolB = capabilityRequest("school-b");
        interceptor.apply(schoolA);
        interceptor.apply(schoolB);

        assertThat(requests).extracting(OAuth2AuthorizeRequest::getClientRegistrationId)
                .containsExactly("device-school-a", "device-school-b");
        assertThat(requests).extracting(request -> request.getPrincipal().getName())
                .containsExactly("onecard-access-service:school-a", "onecard-access-service:school-b");
        assertThat(schoolA.headers().get("Authorization")).containsExactly("Bearer token-device-school-a");
        assertThat(schoolB.headers().get("Authorization")).containsExactly("Bearer token-device-school-b");

        FeignClient client = DeviceRegistryApi.class.getAnnotation(FeignClient.class);
        assertThat(client.path()).isEqualTo("/api/device/internal/v1/tenants");
    }

    @Test
    void rejectsUnknownTenantBeforeRequestingAServiceToken() {
        AccessDeviceRegistryProperties properties = new AccessDeviceRegistryProperties();
        var interceptor = new AccessDeviceRegistryFeignConfiguration()
                .deviceRegistryAccessTokenInterceptor(request -> {
                    throw new AssertionError("Token must not be requested for an unmapped tenant");
                }, properties);

        assertThatThrownBy(() -> interceptor.apply(capabilityRequest("unknown-school")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("No device service credential is configured");
    }

    @Test
    void appliesTheTenantSpecificServiceCredentialToSnapshotCreateAndStatusCalls() {
        List<OAuth2AuthorizeRequest> requests = new ArrayList<>();
        AccessDeviceRegistryProperties properties = new AccessDeviceRegistryProperties();
        properties.setClientRegistrationByTenant(Map.of("school-a", "device-school-a"));
        var interceptor = new AccessDeviceRegistryFeignConfiguration()
                .deviceRegistryAccessTokenInterceptor(request -> {
                    requests.add(request);
                    return authorizedClient(request);
                }, properties);
        RequestTemplate create = snapshotCommandRequest("school-a", null);
        RequestTemplate status = snapshotCommandRequest("school-a",
                "ae8772ae-ce60-490f-b1db-26c90220bcfd");

        interceptor.apply(create);
        interceptor.apply(status);

        assertThat(requests).hasSize(2);
        assertThat(create.headers().get("Authorization")).containsExactly("Bearer token-device-school-a");
        assertThat(status.headers().get("Authorization")).containsExactly("Bearer token-device-school-a");
        assertThat(DeviceAccessSnapshotApi.class.getAnnotation(FeignClient.class).path())
                .isEqualTo("/api/device/internal/v1/tenants");
    }

    @Test
    void appliesTheTenantSpecificServiceCredentialToSigningKeyRotationCommands() {
        List<OAuth2AuthorizeRequest> requests = new ArrayList<>();
        AccessDeviceRegistryProperties properties = new AccessDeviceRegistryProperties();
        properties.setClientRegistrationByTenant(Map.of("school-a", "device-school-a"));
        var interceptor = new AccessDeviceRegistryFeignConfiguration()
                .deviceRegistryAccessTokenInterceptor(request -> {
                    requests.add(request);
                    return authorizedClient(request);
                }, properties);
        RequestTemplate create = signingKeyRotationCommandRequest("school-a", null);
        RequestTemplate status = signingKeyRotationCommandRequest("school-a",
                "ae8772ae-ce60-490f-b1db-26c90220bcfd");

        interceptor.apply(create);
        interceptor.apply(status);

        assertThat(requests).hasSize(2);
        assertThat(create.headers().get("Authorization")).containsExactly("Bearer token-device-school-a");
        assertThat(status.headers().get("Authorization")).containsExactly("Bearer token-device-school-a");
        assertThat(DeviceSigningKeyRotationApi.class.getAnnotation(FeignClient.class).path())
                .isEqualTo("/api/device/internal/v1/tenants");
    }

    private static RequestTemplate capabilityRequest(String tenantId) {
        return new RequestTemplate().method("GET").uri(
                "/" + tenantId + "/devices/controller-1/access-capability");
    }

    private static RequestTemplate snapshotCommandRequest(String tenantId, String commandId) {
        String path = "/" + tenantId + "/devices/controller-1/access-snapshot-commands";
        if (commandId != null) path += "/" + commandId;
        return new RequestTemplate().method(commandId == null ? "POST" : "GET").uri(path);
    }

    private static RequestTemplate signingKeyRotationCommandRequest(String tenantId, String commandId) {
        String path = "/" + tenantId + "/devices/controller-1/signing-key-rotation-commands";
        if (commandId != null) path += "/" + commandId;
        return new RequestTemplate().method(commandId == null ? "POST" : "GET").uri(path);
    }

    private static OAuth2AuthorizedClient authorizedClient(OAuth2AuthorizeRequest request) {
        ClientRegistration registration = ClientRegistration.withRegistrationId(request.getClientRegistrationId())
                .clientId("test-client").clientSecret("test-secret")
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .tokenUri("https://issuer.test/token").build();
        Instant issuedAt = Instant.now();
        OAuth2AccessToken token = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER,
                "token-" + request.getClientRegistrationId(), issuedAt, issuedAt.plusSeconds(60), Set.of());
        return new OAuth2AuthorizedClient(registration, request.getPrincipal().getName(), token);
    }
}
