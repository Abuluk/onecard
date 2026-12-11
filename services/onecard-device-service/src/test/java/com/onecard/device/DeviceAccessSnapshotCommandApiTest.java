package com.onecard.device;

import com.onecard.device.api.dto.AccessSnapshotCommandVO;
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
        "onecard.device.access-snapshot.enabled=true",
        "onecard.security.issuer-uri=http://issuer.test/realms/device-test",
        "onecard.security.audience=onecard-device-service",
        "onecard.security.callers.access-snapshot-manage=phase7-access",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:1/jwks"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DeviceAccessSnapshotCommandApiTest {

    private static final String SCOPE = "onecard.device.access-snapshot.manage";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private DeviceCommandService commandService;

    @Test
    void createsAnIdempotentAccessSnapshotDeviceCommand() throws Exception {
        UUID commandId = UUID.randomUUID();
        Instant expiresAt = Instant.parse("2030-01-01T00:00:00Z");
        DeviceCommandManagementVO command = new DeviceCommandManagementVO(commandId, "school-a", "controller-1",
                "ACCESS_SNAPSHOT_APPLY", 4, null, expiresAt, "a".repeat(64), DeviceCommandStatus.PENDING,
                Instant.parse("2029-01-01T00:00:00Z"), Instant.parse("2029-01-01T00:00:00Z"));
        when(commandService.create(eq("school-a"), eq("controller-1"), eq("access-snapshot-0001"),
                any(CreateDeviceCommandDTO.class), eq("phase7-access")))
                .thenReturn(new DeviceCommandOutcome(command, true));
        String body = "{\"snapshotId\":\"" + UUID.randomUUID() + "\",\"scopeRef\":\"north-zone\","
                + "\"snapshotVersion\":1,\"snapshotDigest\":\"" + "b".repeat(64)
                + "\",\"expiresAt\":\"2030-01-01T00:00:00Z\",\"signedSnapshot\":{\"signature\":\"sig\"},"
                + "\"signedCredentialSnapshot\":{\"signature\":\"credential-sig\"},"
                + "\"signedConsumptionSnapshot\":{\"signature\":\"consumption-sig\"}}";

        mockMvc.perform(post(path()).header("Authorization", bearer("allowed"))
                        .header("Idempotency-Key", "access-snapshot-0001")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.commandId").value(commandId.toString()))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.payloadDigest").value("a".repeat(64)));

        var requestCaptor = org.mockito.ArgumentCaptor.forClass(CreateDeviceCommandDTO.class);
        verify(commandService).create(eq("school-a"), eq("controller-1"), eq("access-snapshot-0001"),
                requestCaptor.capture(), eq("phase7-access"));
        assertThat(requestCaptor.getValue().commandType()).isEqualTo("ACCESS_SNAPSHOT_APPLY");
        assertThat(requestCaptor.getValue().payload().get("scopeRef").asText()).isEqualTo("north-zone");
        assertThat(requestCaptor.getValue().payload().get("signedSnapshot").get("signature").asText())
                .isEqualTo("sig");
        assertThat(requestCaptor.getValue().payload().get("signedCredentialSnapshot").get("signature").asText())
                .isEqualTo("credential-sig");
        assertThat(requestCaptor.getValue().payload().get("signedConsumptionSnapshot").get("signature").asText())
                .isEqualTo("consumption-sig");
    }

    @Test
    void onlyTheAllowlistedTenantBoundAccessCallerCanCreateSnapshotCommands() throws Exception {
        String body = "{\"snapshotId\":\"" + UUID.randomUUID() + "\",\"scopeRef\":\"north-zone\","
                + "\"snapshotVersion\":1,\"snapshotDigest\":\"" + "b".repeat(64)
                + "\",\"expiresAt\":\"2030-01-01T00:00:00Z\",\"signedSnapshot\":{\"signature\":\"sig\"}}";

        mockMvc.perform(post(path()).header("Authorization", bearer("wrong-client"))
                        .header("Idempotency-Key", "access-snapshot-0002")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(path()).header("Authorization", bearer("wrong-scope"))
                        .header("Idempotency-Key", "access-snapshot-0003")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(path()).header("Authorization", bearer("wrong-tenant"))
                        .header("Idempotency-Key", "access-snapshot-0004")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    void exposesTheAcknowledgedApplyResultForAnAccessSnapshotCommand() throws Exception {
        UUID commandId = UUID.randomUUID();
        AccessSnapshotCommandVO command = new AccessSnapshotCommandVO(commandId, "school-a", "controller-1", 4,
                DeviceCommandStatus.ACKNOWLEDGED, DeviceCommandAckResult.APPLIED, "a".repeat(64), "c".repeat(64),
                tools.jackson.databind.json.JsonMapper.builder().build()
                        .readTree("{\"snapshotVersion\":4,\"snapshotDigest\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\"}"),
                1, Instant.parse("2030-01-01T00:00:00Z"), Instant.parse("2029-01-01T00:00:00Z"));
        when(commandService.getAccessSnapshotStatus("school-a", "controller-1", commandId)).thenReturn(command);

        mockMvc.perform(get(path() + "/" + commandId).header("Authorization", bearer("allowed")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACKNOWLEDGED"))
                .andExpect(jsonPath("$.data.acknowledgementResult").value("APPLIED"))
                .andExpect(jsonPath("$.data.acknowledgementDigest").value("c".repeat(64)))
                .andExpect(jsonPath("$.data.acknowledgementPayload.snapshotVersion").value(4));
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
        return path("school-a");
    }

    private static String path(String tenantId) {
        return "/api/device/internal/v1/tenants/" + tenantId
                + "/devices/controller-1/access-snapshot-commands";
    }
}
