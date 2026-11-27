package com.onecard.device.controller;

import com.onecard.common.exception.GlobalExceptionHandler;
import com.onecard.device.api.dto.DeviceProtocol;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.api.dto.DeviceType;
import com.onecard.device.dto.DeviceLifecycleDTO;
import com.onecard.device.dto.DeviceManagementReasonCode;
import com.onecard.device.service.DeviceRegistryService;
import com.onecard.device.vo.DeviceManagementVO;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = DeviceRegistryManagementController.class, excludeAutoConfiguration = {
        OAuth2ResourceServerAutoConfiguration.class})
@AutoConfigureMockMvc(addFilters = false)
@Import({GlobalExceptionHandler.class})
@ActiveProfiles("test")
class DeviceRegistryManagementControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DeviceRegistryService service;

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
    void bindsManagementKeyReasonAndAuthenticatedCaller() throws Exception {
        DeviceManagementVO device = new DeviceManagementVO("school-a", "terminal-a", DeviceType.CONSUMPTION,
                DeviceProtocol.HTTP_JSON, "a".repeat(64), DeviceStatus.SUSPENDED, Instant.EPOCH, Instant.EPOCH);
        when(service.suspend(eq("school-a"), eq("terminal-a"), eq("suspend-key-1"),
                eq(new DeviceLifecycleDTO(DeviceManagementReasonCode.MAINTENANCE)), eq("device-provisioner")))
                .thenReturn(device);

        mockMvc.perform(post("/api/device/management/v1/tenants/school-a/devices/terminal-a/suspend")
                        .header("Idempotency-Key", "suspend-key-1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reasonCode\":\"MAINTENANCE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUSPENDED"));

        verify(service).suspend("school-a", "terminal-a", "suspend-key-1",
                new DeviceLifecycleDTO(DeviceManagementReasonCode.MAINTENANCE), "device-provisioner");
    }

    @Test
    void rejectsMissingIdempotencyKeyBeforeCallingService() throws Exception {
        mockMvc.perform(post("/api/device/management/v1/tenants/school-a/devices/terminal-a/revoke")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reasonCode\":\"OTHER\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        verifyNoInteractions(service);
    }
}
