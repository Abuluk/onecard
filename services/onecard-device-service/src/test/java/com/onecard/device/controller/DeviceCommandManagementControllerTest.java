package com.onecard.device.controller;

import com.onecard.common.exception.GlobalExceptionHandler;
import com.onecard.device.api.dto.DeviceCommandStatus;
import com.onecard.device.api.dto.DeviceCommandStatus;
import com.onecard.device.dto.CreateDeviceCommandDTO;
import com.onecard.device.service.DeviceCommandService;
import com.onecard.device.vo.DeviceCommandManagementVO;
import com.onecard.device.vo.DeviceCommandStatusVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.servlet.OAuth2ResourceServerAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static tools.jackson.databind.json.JsonMapper.builder;

@WebMvcTest(controllers = DeviceCommandManagementController.class, excludeAutoConfiguration = {
        OAuth2ResourceServerAutoConfiguration.class})
@AutoConfigureMockMvc(addFilters = false)
@Import({GlobalExceptionHandler.class})
@ActiveProfiles("test")
class DeviceCommandManagementControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DeviceCommandService service;

    @BeforeEach
    void authenticateAsProvisioningClient() {
        Jwt jwt = Jwt.withTokenValue("test").header("alg", "none").subject("device-provisioner")
                .claim("azp", "device-provisioner").claim("tenant_id", "school-a").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void bindsManagementPathIdempotencyAndAuthenticatedCaller() throws Exception {
        CreateDeviceCommandDTO request = new CreateDeviceCommandDTO("SYNC_CLOCK", null,
                Instant.parse("2030-11-27T00:00:00Z"), builder().build().readTree("{\"epoch\":1}"));
        DeviceCommandManagementVO command = new DeviceCommandManagementVO(UUID.fromString(
                "ae8772ae-ce60-490f-b1db-26c90220bcfd"), "school-a", "terminal-a", "SYNC_CLOCK", 1, null,
                Instant.parse("2030-11-27T00:00:00Z"), "c".repeat(64), DeviceCommandStatus.PENDING,
                Instant.parse("2026-11-27T00:00:00Z"), Instant.parse("2026-11-27T00:00:00Z"));
        when(service.create(eq("school-a"), eq("terminal-a"), eq("command-key-1"), eq(request),
                eq("device-provisioner"))).thenReturn(new com.onecard.device.service.DeviceCommandOutcome(command, true));

        mockMvc.perform(post("/api/device/management/v1/tenants/school-a/devices/terminal-a/commands")
                        .header("Idempotency-Key", "command-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"commandType\":\"SYNC_CLOCK\",\"expiresAt\":\"2030-11-27T00:00:00Z\","
                                + "\"payload\":{\"epoch\":1}}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.commandId").value(command.commandId().toString()))
                .andExpect(jsonPath("$.data.status").value("PENDING"));

        verify(service).create("school-a", "terminal-a", "command-key-1", request, "device-provisioner");
    }

    @Test
    void rejectsMissingIdempotencyKeyBeforeCallingService() throws Exception {
        mockMvc.perform(post("/api/device/management/v1/tenants/school-a/devices/terminal-a/commands")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"commandType\":\"SYNC_CLOCK\",\"expiresAt\":\"2030-11-27T00:00:00Z\","
                                + "\"payload\":{}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        verifyNoInteractions(service);
    }

    @Test
    void queriesFinalCommandStatusByCommandId() throws Exception {
        UUID commandId = UUID.fromString("ae8772ae-ce60-490f-b1db-26c90220bcfd");
        DeviceCommandStatusVO commandStatus = new DeviceCommandStatusVO(commandId, "school-a", "terminal-a",
                "SYNC_CLOCK", 1, DeviceCommandStatus.DEAD_LETTERED, 6,
                Instant.parse("2030-11-27T00:00:00Z"), Instant.parse("2026-11-27T00:00:00Z"));
        when(service.getStatus("school-a", "terminal-a", commandId)).thenReturn(commandStatus);

        mockMvc.perform(get("/api/device/management/v1/tenants/school-a/devices/terminal-a/commands/" + commandId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DEAD_LETTERED"))
                .andExpect(jsonPath("$.data.deliveryAttempts").value(6));

        verify(service).getStatus("school-a", "terminal-a", commandId);
    }
}
