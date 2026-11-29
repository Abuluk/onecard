package com.onecard.device.controller;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.device.dto.SetDeviceShadowDTO;
import com.onecard.device.service.DeviceShadowService;
import com.onecard.device.vo.DeviceShadowDesiredVO;
import com.onecard.device.vo.DeviceShadowVO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/shadow")
@Validated
public class DeviceShadowManagementController {

    private final DeviceShadowService service;

    public DeviceShadowManagementController(DeviceShadowService service) {
        this.service = service;
    }

    @GetMapping
    public Result<DeviceShadowVO> get(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId) {
        return Result.success(service.get(tenantId, terminalId));
    }

    @PutMapping("/desired")
    public Result<DeviceShadowDesiredVO> setDesired(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @RequestHeader(value = "Idempotency-Key", required = false) @NotBlank @Size(min = 8, max = 128)
            @Pattern(regexp = "^[A-Za-z0-9._:-]+$") String idempotencyKey,
            @Valid @RequestBody SetDeviceShadowDTO request) {
        return Result.success(service.setDesired(tenantId, terminalId, idempotencyKey, request, callerClientId()));
    }

    private static String callerClientId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
            String clientId = jwtAuthentication.getToken().getClaimAsString("azp");
            if (clientId != null && !clientId.isBlank()) return clientId;
        }
        throw new BizException("ACCESS_DENIED", "Device shadow caller identity is missing");
    }
}
