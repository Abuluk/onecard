package com.onecard.device.controller;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.device.dto.RegisterDeviceDTO;
import com.onecard.device.dto.SetDeviceOfflinePolicyDTO;
import com.onecard.device.dto.DeviceLifecycleDTO;
import com.onecard.device.dto.RotateDeviceCertificateDTO;
import com.onecard.device.service.DeviceRegistrationOutcome;
import com.onecard.device.service.DeviceRegistryService;
import com.onecard.device.service.DeviceOfflinePolicyService;
import com.onecard.device.vo.DeviceManagementVO;
import com.onecard.device.vo.DeviceOfflinePolicyVO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/device/management/v1/tenants/{tenantId}/devices")
@Validated
public class DeviceRegistryManagementController {

    private final DeviceRegistryService service;
    private final DeviceOfflinePolicyService offlinePolicies;

    public DeviceRegistryManagementController(DeviceRegistryService service, DeviceOfflinePolicyService offlinePolicies) {
        this.service = service;
        this.offlinePolicies = offlinePolicies;
    }

    @PostMapping
    public ResponseEntity<Result<DeviceManagementVO>> register(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @Valid @RequestBody RegisterDeviceDTO request) {
        DeviceRegistrationOutcome outcome = service.register(tenantId, request, callerClientId());
        HttpStatus status = outcome.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(Result.success(outcome.device()));
    }

    @GetMapping("/{terminalId}")
    public Result<DeviceManagementVO> get(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId) {
        return Result.success(service.get(tenantId, terminalId));
    }

    @PutMapping("/{terminalId}/cards/{cardId}/offline-policy")
    public Result<DeviceOfflinePolicyVO> setOfflinePolicy(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @PathVariable java.util.UUID cardId,
            @Valid @RequestBody SetDeviceOfflinePolicyDTO request) {
        return Result.success(offlinePolicies.set(tenantId, terminalId, cardId, request, callerClientId()));
    }

    @PostMapping("/{terminalId}/suspend")
    public Result<DeviceManagementVO> suspend(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @RequestHeader(value = "Idempotency-Key", required = false) @NotBlank @Size(min = 8, max = 128)
            @Pattern(regexp = "^[A-Za-z0-9._:-]+$") String idempotencyKey,
            @Valid @RequestBody DeviceLifecycleDTO request) {
        return Result.success(service.suspend(tenantId, terminalId, idempotencyKey, request, callerClientId()));
    }

    @PostMapping("/{terminalId}/resume")
    public Result<DeviceManagementVO> resume(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @RequestHeader(value = "Idempotency-Key", required = false) @NotBlank @Size(min = 8, max = 128)
            @Pattern(regexp = "^[A-Za-z0-9._:-]+$") String idempotencyKey,
            @Valid @RequestBody DeviceLifecycleDTO request) {
        return Result.success(service.resume(tenantId, terminalId, idempotencyKey, request, callerClientId()));
    }

    @PostMapping("/{terminalId}/revoke")
    public Result<DeviceManagementVO> revoke(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @RequestHeader(value = "Idempotency-Key", required = false) @NotBlank @Size(min = 8, max = 128)
            @Pattern(regexp = "^[A-Za-z0-9._:-]+$") String idempotencyKey,
            @Valid @RequestBody DeviceLifecycleDTO request) {
        return Result.success(service.revoke(tenantId, terminalId, idempotencyKey, request, callerClientId()));
    }

    @PostMapping("/{terminalId}/certificate-rotation")
    public Result<DeviceManagementVO> rotateCertificate(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @RequestHeader(value = "Idempotency-Key", required = false) @NotBlank @Size(min = 8, max = 128)
            @Pattern(regexp = "^[A-Za-z0-9._:-]+$") String idempotencyKey,
            @Valid @RequestBody RotateDeviceCertificateDTO request) {
        return Result.success(service.rotateCertificate(tenantId, terminalId, idempotencyKey, request,
                callerClientId()));
    }

    private static String callerClientId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
            String clientId = jwtAuthentication.getToken().getClaimAsString("azp");
            if (clientId != null && !clientId.isBlank()) return clientId;
        }
        throw new BizException("ACCESS_DENIED", "Device registry caller identity is missing");
    }
}
