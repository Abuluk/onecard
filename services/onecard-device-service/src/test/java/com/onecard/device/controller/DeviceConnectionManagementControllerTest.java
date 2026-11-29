package com.onecard.device.controller;

import com.onecard.common.exception.GlobalExceptionHandler;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.service.DeviceHeartbeatService;
import com.onecard.device.vo.DeviceConnectionStatus;
import com.onecard.device.vo.DeviceConnectionVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.servlet.OAuth2ResourceServerAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = DeviceConnectionManagementController.class, excludeAutoConfiguration = {
        OAuth2ResourceServerAutoConfiguration.class})
@AutoConfigureMockMvc(addFilters = false)
@Import({GlobalExceptionHandler.class})
@ActiveProfiles("test")
class DeviceConnectionManagementControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DeviceHeartbeatService service;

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
    void returnsConnectionStateForAuthorizedTenantPath() throws Exception {
        Instant now = Instant.parse("2026-11-29T10:00:00Z");
        DeviceConnectionVO connection = new DeviceConnectionVO("school-a", "terminal-a", DeviceStatus.ACTIVE,
                DeviceConnectionStatus.ONLINE, "HTTP_JSON_V1", "firmware-1", 42, now, now);
        when(service.getConnection("school-a", "terminal-a")).thenReturn(connection);

        mockMvc.perform(get("/api/device/management/v1/tenants/school-a/devices/terminal-a/connection"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deviceStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.data.connectionStatus").value("ONLINE"))
                .andExpect(jsonPath("$.data.lastLocalSeqNo").value(42));

        verify(service).getConnection("school-a", "terminal-a");
    }
}
