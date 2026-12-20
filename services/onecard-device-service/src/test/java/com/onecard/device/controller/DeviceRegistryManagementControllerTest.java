package com.onecard.device.controller;

import com.onecard.common.exception.GlobalExceptionHandler;
import com.onecard.device.api.dto.DeviceProtocol;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.api.dto.DeviceType;
import com.onecard.device.dto.DeviceLifecycleDTO;
import com.onecard.device.dto.DeviceManagementReasonCode;
import com.onecard.device.dto.SetDeviceOfflinePolicyDTO;
import com.onecard.device.service.DeviceOfflinePolicyService;
import com.onecard.device.service.DeviceRegistryService;
import com.onecard.device.vo.DeviceOfflinePolicyVO;
import com.onecard.device.vo.DeviceOfflinePolicyConfigurationVO;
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
import java.util.UUID;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.assertj.core.api.Assertions.assertThat;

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

    @MockitoBean
    private DeviceOfflinePolicyService offlinePolicies;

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

    @Test
    void setsAnOfflinePolicyForTheAuthenticatedDevice() throws Exception {
        UUID cardId = UUID.fromString("22222222-2222-4222-8222-222222222222");
        UUID accountId = UUID.fromString("11111111-1111-4111-8111-111111111111");
        UUID reservationId = UUID.fromString("33333333-3333-4333-8333-333333333333");
        when(offlinePolicies.set(eq("school-a"), eq("terminal-a"), eq(cardId), any(), eq("device-provisioner")))
                .thenReturn(new DeviceOfflinePolicyVO(1, accountId, cardId, reservationId, 3, "10000", "10000",
                        "500", Instant.parse("2030-01-01T00:00:00Z"), JsonMapper.builder().build()
                                .readTree("[{\"cardId\":\"" + cardId + "\",\"reason\":\"LOSS_REPORT\",\"mode\":3}]")));

        mockMvc.perform(put("/api/device/management/v1/tenants/school-a/devices/terminal-a/cards/" + cardId
                        + "/offline-policy")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":\"" + accountId + "\",\"reservationId\":\"" + reservationId
                                + "\",\"policyVersion\":1,\"maxTransactionAmount\":\"5.00\","
                                + "\"freezeEntries\":[{\"cardId\":\"" + cardId
                                + "\",\"reason\":\"LOSS_REPORT\",\"mode\":3}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.poolLimitMinor").value("10000"));

        ArgumentCaptor<SetDeviceOfflinePolicyDTO> request = ArgumentCaptor.forClass(SetDeviceOfflinePolicyDTO.class);
        verify(offlinePolicies).set(eq("school-a"), eq("terminal-a"), eq(cardId), request.capture(),
                eq("device-provisioner"));
        assertThat(request.getValue().policyVersion()).isEqualTo(1);
        assertThat(request.getValue().maxTransactionAmount()).isEqualTo("5.00");
    }

    @Test
    void readsOfflinePolicyConfigurationEvenWhenItsReservationIsClosed() throws Exception {
        UUID cardId = UUID.fromString("22222222-2222-4222-8222-222222222222");
        UUID accountId = UUID.fromString("11111111-1111-4111-8111-111111111111");
        UUID reservationId = UUID.fromString("33333333-3333-4333-8333-333333333333");
        when(offlinePolicies.getConfiguration("school-a", "terminal-a", cardId))
                .thenReturn(new DeviceOfflinePolicyConfigurationVO(accountId, cardId, reservationId, 4,
                        com.onecard.account.api.dto.ReservationStatus.RELEASED, "0.00"));

        mockMvc.perform(get("/api/device/management/v1/tenants/school-a/devices/terminal-a/cards/" + cardId
                        + "/offline-policy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.policyVersion").value(4))
                .andExpect(jsonPath("$.data.reservationStatus").value("RELEASED"))
                .andExpect(jsonPath("$.data.remainingAmount").value("0.00"));

        verify(offlinePolicies).getConfiguration("school-a", "terminal-a", cardId);
    }
}
