package com.onecard.device.controller;

import com.onecard.common.exception.GlobalExceptionHandler;
import com.onecard.device.service.DeviceOutboxReplayOutcome;
import com.onecard.device.service.DeviceOutboxReplayService;
import com.onecard.device.vo.DeviceOutboxReplayVO;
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

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = DeviceOutboxReplayController.class, properties = {
        "onecard.device.registry.enabled=true",
        "onecard.device.outbox.enabled=true"
}, excludeAutoConfiguration = {OAuth2ResourceServerAutoConfiguration.class})
@AutoConfigureMockMvc(addFilters = false)
@Import(GlobalExceptionHandler.class)
@ActiveProfiles("test")
class DeviceOutboxReplayControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DeviceOutboxReplayService service;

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
    void bindsReplayIdempotencyAndCaller() throws Exception {
        UUID eventId = UUID.fromString("ae8772ae-ce60-490f-b1db-26c90220bcfd");
        DeviceOutboxReplayVO replay = new DeviceOutboxReplayVO(eventId, "PENDING", 20,
                Instant.parse("2026-12-01T00:00:00Z"));
        when(service.replay("school-a", "terminal-a", eventId, "outbox-replay-1", "device-provisioner"))
                .thenReturn(new DeviceOutboxReplayOutcome(replay, true));

        mockMvc.perform(post("/api/device/management/v1/tenants/school-a/devices/terminal-a/outbox/"
                        + eventId + "/replays")
                        .header("Idempotency-Key", "outbox-replay-1"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.eventId").value(eventId.toString()))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.previousAttempts").value(20));

        verify(service).replay("school-a", "terminal-a", eventId, "outbox-replay-1", "device-provisioner");
    }

    @Test
    void rejectsMissingReplayIdempotencyKeyBeforeCallingService() throws Exception {
        mockMvc.perform(post("/api/device/management/v1/tenants/school-a/devices/terminal-a/outbox/"
                + "ae8772ae-ce60-490f-b1db-26c90220bcfd/replays"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        verifyNoInteractions(service);
    }

    @Test
    void rejectsReplayRequestFieldsBeforeCallingService() throws Exception {
        mockMvc.perform(post("/api/device/management/v1/tenants/school-a/devices/terminal-a/outbox/"
                        + "ae8772ae-ce60-490f-b1db-26c90220bcfd/replays")
                        .header("Idempotency-Key", "outbox-replay-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"force\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        verifyNoInteractions(service);
    }
}
