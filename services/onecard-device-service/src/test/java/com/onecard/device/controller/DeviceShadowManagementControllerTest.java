package com.onecard.device.controller;

import com.onecard.common.exception.GlobalExceptionHandler;
import com.onecard.device.dto.SetDeviceShadowDTO;
import com.onecard.device.service.DeviceShadowService;
import com.onecard.device.vo.DeviceShadowDesiredVO;
import com.onecard.device.vo.DeviceShadowVO;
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
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = DeviceShadowManagementController.class, excludeAutoConfiguration = {
        OAuth2ResourceServerAutoConfiguration.class})
@AutoConfigureMockMvc(addFilters = false)
@Import({GlobalExceptionHandler.class})
@ActiveProfiles("test")
class DeviceShadowManagementControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DeviceShadowService service;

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
    void returnsDesiredAndReportedStateForTheRequestedDevice() throws Exception {
        var state = JsonMapper.builder().build().readTree("{\"brightness\":70}");
        when(service.get("school-a", "terminal-a")).thenReturn(new DeviceShadowVO("school-a", "terminal-a",
                3, state, "a".repeat(64), Instant.parse("2026-11-29T10:00:00Z"),
                2, state, "b".repeat(64), Instant.parse("2026-11-29T09:59:00Z")));

        mockMvc.perform(get("/api/device/management/v1/tenants/school-a/devices/terminal-a/shadow"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.desiredVersion").value(3))
                .andExpect(jsonPath("$.data.reportedVersion").value(2))
                .andExpect(jsonPath("$.data.desiredState.brightness").value(70));

        verify(service).get("school-a", "terminal-a");
    }

    @Test
    void bindsVersionGuardIdempotencyAndAuthenticatedCaller() throws Exception {
        var state = JsonMapper.builder().build().readTree("{\"brightness\":70}");
        SetDeviceShadowDTO request = new SetDeviceShadowDTO(4L, state);
        when(service.setDesired(eq("school-a"), eq("terminal-a"), eq("shadow-key-001"), eq(request),
                eq("device-provisioner"))).thenReturn(new DeviceShadowDesiredVO("school-a", "terminal-a", 5,
                        state, "c".repeat(64), Instant.parse("2026-11-29T10:00:00Z")));

        mockMvc.perform(put("/api/device/management/v1/tenants/school-a/devices/terminal-a/shadow/desired")
                        .header("Idempotency-Key", "shadow-key-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":4,\"desiredState\":{\"brightness\":70}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.desiredVersion").value(5))
                .andExpect(jsonPath("$.data.desiredState.brightness").value(70));

        verify(service).setDesired("school-a", "terminal-a", "shadow-key-001", request, "device-provisioner");
    }

    @Test
    void rejectsMissingIdempotencyKeyAndVersionBeforeCallingService() throws Exception {
        mockMvc.perform(put("/api/device/management/v1/tenants/school-a/devices/terminal-a/shadow/desired")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"desiredState\":{\"brightness\":70}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        verifyNoInteractions(service);
    }
}
