package com.onecard.device;

import com.onecard.device.api.dto.AccessSigningKeyRotationCommandVO;
import com.onecard.device.api.dto.DeviceCommandAckResult;
import com.onecard.device.api.dto.DeviceCommandStatus;
import com.onecard.device.dto.CreateDeviceCommandDTO;
import com.onecard.device.service.DeviceCommandOutcome;
import com.onecard.device.service.DeviceCommandService;
import com.onecard.device.vo.DeviceCommandManagementVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "onecard.device.registry.enabled=true",
        "onecard.device.signing-key-rotation.enabled=true",
        "onecard.security.issuer-uri=http://issuer.test/realms/device-test",
        "onecard.security.audience=onecard-device-service",
        "onecard.security.callers.signing-key-rotation-manage=phase7-access",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:1/jwks"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DeviceSigningKeyRotationCommandApiTest {

    private static final String SCOPE = "onecard.device.signing-key-rotation.manage";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private DeviceCommandService commandService;

    @Test
    void createsAndReadsSigningKeyRotationCommandsThroughTheDurableDeviceCommandService() throws Exception {
        UUID commandId = UUID.randomUUID();
        Instant expiresAt = Instant.parse("2030-01-01T00:00:00Z");
        DeviceCommandManagementVO command = new DeviceCommandManagementVO(commandId, "school-a", "controller-1",
                "ACCESS_SIGNING_KEY_ROTATION", 7, null, expiresAt, "a".repeat(64), DeviceCommandStatus.PENDING,
                Instant.parse("2029-01-01T00:00:00Z"), Instant.parse("2029-01-01T00:00:00Z"));
        when(commandService.create(eq("school-a"), eq("controller-1"), eq("rotation-prepare-0001"),
                any(CreateDeviceCommandDTO.class), eq("phase7-access")))
                .thenReturn(new DeviceCommandOutcome(command, true));
        String body = "{\"rotationId\":\"" + UUID.randomUUID() + "\",\"action\":\"PREPARE\","
                + "\"previousKeyId\":\"access-key-v1\",\"replacementKeyId\":\"access-key-v2\","
                + "\"signatureAlgorithm\":\"Ed25519\",\"replacementPublicKeyX509Base64\":"
                + "\"MCowBQYDK2VwAyEA\",\"expiresAt\":\"2030-01-01T00:00:00Z\","
                + "\"previousKeyAcceptUntil\":\"9999-12-31T23:59:59Z\"}";

        mockMvc.perform(post(path()).header("Authorization", bearer("allowed"))
                        .header("Idempotency-Key", "rotation-prepare-0001")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.commandId").value(commandId.toString()))
                .andExpect(jsonPath("$.data.status").value("PENDING"));

        var requestCaptor = org.mockito.ArgumentCaptor.forClass(CreateDeviceCommandDTO.class);
        verify(commandService).create(eq("school-a"), eq("controller-1"), eq("rotation-prepare-0001"),
                requestCaptor.capture(), eq("phase7-access"));
        assertThat(requestCaptor.getValue().commandType()).isEqualTo("ACCESS_SIGNING_KEY_ROTATION");
        assertThat(requestCaptor.getValue().payload().get("action").asText()).isEqualTo("PREPARE");
        assertThat(requestCaptor.getValue().payload().get("replacementKeyId").asText())
                .isEqualTo("access-key-v2");

        AccessSigningKeyRotationCommandVO acknowledged = new AccessSigningKeyRotationCommandVO(commandId,
                "school-a", "controller-1", 7, DeviceCommandStatus.ACKNOWLEDGED, DeviceCommandAckResult.APPLIED,
                tools.jackson.databind.json.JsonMapper.builder().build()
                        .readTree("{\"rotationId\":\"" + UUID.randomUUID() + "\",\"action\":\"PREPARE\"}"),
                expiresAt, Instant.parse("2029-01-01T00:00:00Z"));
        when(commandService.getSigningKeyRotationStatus("school-a", "controller-1", commandId))
                .thenReturn(acknowledged);
        mockMvc.perform(get(path() + "/" + commandId).header("Authorization", bearer("allowed")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACKNOWLEDGED"))
                .andExpect(jsonPath("$.data.acknowledgementResult").value("APPLIED"));
    }

    @Test
    void protectsTheCommandEndpointWithCallerScopeAndTenantClaims() throws Exception {
        String body = "{\"rotationId\":\"" + UUID.randomUUID() + "\",\"action\":\"PREPARE\","
                + "\"previousKeyId\":\"access-key-v1\",\"replacementKeyId\":\"access-key-v2\","
                + "\"signatureAlgorithm\":\"Ed25519\",\"replacementPublicKeyX509Base64\":"
                + "\"MCowBQYDK2VwAyEA\",\"expiresAt\":\"2030-01-01T00:00:00Z\","
                + "\"previousKeyAcceptUntil\":\"9999-12-31T23:59:59Z\"}";

        mockMvc.perform(post(path()).header("Authorization", bearer("wrong-client"))
                        .header("Idempotency-Key", "rotation-prepare-0002")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(path()).header("Authorization", bearer("wrong-scope"))
                        .header("Idempotency-Key", "rotation-prepare-0003")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(path()).header("Authorization", bearer("wrong-tenant"))
                        .header("Idempotency-Key", "rotation-prepare-0004")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
    }

    private String bearer(String token) {
        when(jwtDecoder.decode(token)).thenReturn(jwt(token));
        return "Bearer " + token;
    }

    private static Jwt jwt(String token) {
        String azp = "wrong-client".equals(token) ? "other-client" : "phase7-access";
        String scope = "wrong-scope".equals(token) ? "onecard.device.registry.read" : SCOPE;
        String tenant = "wrong-tenant".equals(token) ? "school-b" : "school-a";
        Instant issuedAt = Instant.now();
        return Jwt.withTokenValue(token).header("alg", "none").subject(azp).claim("azp", azp)
                .claim("tenant_id", tenant).claim("scope", scope)
                .issuedAt(issuedAt).expiresAt(issuedAt.plusSeconds(300)).build();
    }

    private static String path() {
        return "/api/device/internal/v1/tenants/school-a/devices/controller-1/signing-key-rotation-commands";
    }
}
