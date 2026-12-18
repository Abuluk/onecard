package com.onecard.account.config;

import com.onecard.account.service.AccountIdentityProvisioner;
import com.onecard.common.exception.BizException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
@ConditionalOnProperty(name = "onecard.keycloak.account-provisioning.enabled", havingValue = "true")
public class KeycloakAccountProvisioner implements AccountIdentityProvisioner {
    private static final ParameterizedTypeReference<List<Map<String, Object>>> USERS_TYPE =
            new ParameterizedTypeReference<>() {};

    private final RestClient restClient;
    private final String realm;
    private final String clientId;
    private final String clientSecret;

    public KeycloakAccountProvisioner(
            @Value("${onecard.keycloak.admin-base-url}") String baseUrl,
            @Value("${onecard.keycloak.realm:onecard-dev}") String realm,
            @Value("${onecard.keycloak.provisioner-client-id:onecard-account-provisioner}") String clientId,
            @Value("${onecard.keycloak.provisioner-client-secret}") String clientSecret) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        requestFactory.setReadTimeout(Duration.ofSeconds(3));
        this.restClient = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
        this.realm = realm;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
    }

    @Override
    public UUID provision(String username, String email, String temporaryPassword, String operationId) {
        String token = accessToken();
        Map<String, Object> existing = findByUsername(token, username);
        if (existing != null) {
            requireSameOperation(existing, operationId);
            UUID userId = UUID.fromString((String) existing.get("id"));
            return userId;
        }

        Map<String, Object> attributes = Map.of("onecardProvisioningOperationId", List.of(operationId));
        Map<String, Object> credential = Map.of("type", "password", "value", temporaryPassword, "temporary", true);
        Map<String, Object> user = Map.of(
                "username", username,
                "email", email,
                "enabled", false,
                "emailVerified", false,
                "requiredActions", List.of("UPDATE_PASSWORD"),
                "attributes", attributes,
                "credentials", List.of(credential));
        try {
            URI location = restClient.post()
                    .uri("/admin/realms/{realm}/users", realm)
                    .headers(headers -> headers.setBearerAuth(token))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(user)
                    .retrieve()
                    .toBodilessEntity()
                    .getHeaders()
                    .getLocation();
            UUID userId = userIdFromLocation(location);
            return userId;
        } catch (RestClientException | IllegalArgumentException failure) {
            Map<String, Object> raced = findByUsername(token, username);
            if (raced == null) throw identityFailure(failure);
            requireSameOperation(raced, operationId);
            return UUID.fromString((String) raced.get("id"));
        }
    }

    @Override
    public void activate(UUID userId) {
        String token = accessToken();
        Map<String, Object> user = restClient.get()
                .uri("/admin/realms/{realm}/users/{userId}", realm, userId)
                .headers(headers -> headers.setBearerAuth(token))
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        if (user == null) throw identityFailure(null);
        Map<String, Object> enabledUser = new LinkedHashMap<>(user);
        enabledUser.put("enabled", true);
        restClient.put()
                .uri("/admin/realms/{realm}/users/{userId}", realm, userId)
                .headers(headers -> headers.setBearerAuth(token))
                .contentType(MediaType.APPLICATION_JSON)
                .body(enabledUser)
                .retrieve()
                .toBodilessEntity();
        assignUserRole(token, userId);
    }

    private String accessToken() {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret);
        try {
            Map<String, Object> token = restClient.post()
                    .uri("/realms/{realm}/protocol/openid-connect/token", realm)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            Object accessToken = token == null ? null : token.get("access_token");
            if (accessToken instanceof String value && !value.isBlank()) return value;
        } catch (RestClientException failure) {
            throw identityFailure(failure);
        }
        throw identityFailure(null);
    }

    private Map<String, Object> findByUsername(String token, String username) {
        List<Map<String, Object>> users = restClient.get()
                .uri(uriBuilder -> uriBuilder.path("/admin/realms/{realm}/users")
                        .queryParam("username", username)
                        .queryParam("exact", true)
                        .build(realm))
                .headers(headers -> headers.setBearerAuth(token))
                .retrieve()
                .body(USERS_TYPE);
        if (users == null || users.isEmpty()) return null;
        if (users.size() != 1) throw identityFailure(null);
        return users.getFirst();
    }

    private void assignUserRole(String token, UUID userId) {
        Map<String, Object> role = restClient.get()
                .uri("/admin/realms/{realm}/roles/{roleName}", realm, "onecard-user")
                .headers(headers -> headers.setBearerAuth(token))
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        if (role == null) throw identityFailure(null);
        restClient.post()
                .uri("/admin/realms/{realm}/users/{userId}/role-mappings/realm", realm, userId)
                .headers(headers -> headers.setBearerAuth(token))
                .contentType(MediaType.APPLICATION_JSON)
                .body(List.of(role))
                .retrieve()
                .toBodilessEntity();
    }

    private static void requireSameOperation(Map<String, Object> user, String operationId) {
        Object rawAttributes = user.get("attributes");
        if (!(rawAttributes instanceof Map<?, ?> attributes)) throw identityConflict();
        Object rawOperation = attributes.get("onecardProvisioningOperationId");
        String existingOperation = rawOperation instanceof List<?> values && !values.isEmpty()
                ? String.valueOf(values.getFirst()) : null;
        if (!operationId.equals(existingOperation)) throw identityConflict();
    }

    private static UUID userIdFromLocation(URI location) {
        if (location == null) throw identityFailure(null);
        String path = location.getPath();
        int separator = path.lastIndexOf('/');
        if (separator < 0 || separator == path.length() - 1) throw identityFailure(null);
        return UUID.fromString(path.substring(separator + 1));
    }

    private static BizException identityConflict() {
        return new BizException("IDENTITY_USERNAME_CONFLICT",
                "The Keycloak username is already associated with another account operation");
    }

    private static BizException identityFailure(Throwable cause) {
        return new BizException("IDENTITY_PROVISIONING_FAILED", "Keycloak account provisioning failed");
    }
}
