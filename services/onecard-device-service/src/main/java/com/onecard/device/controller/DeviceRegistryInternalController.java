package com.onecard.device.controller;

import com.onecard.common.result.Result;
import com.onecard.device.api.dto.ControllerAccessCapabilityVO;
import com.onecard.device.api.dto.DeviceRegistryVO;
import com.onecard.device.service.DeviceAccessCapabilityService;
import com.onecard.device.service.DeviceRegistryService;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/device/internal/v1/tenants/{tenantId}/devices")
@Validated
public class DeviceRegistryInternalController {

    private final DeviceRegistryService service;
    private final DeviceAccessCapabilityService capabilityService;

    public DeviceRegistryInternalController(DeviceRegistryService service,
            DeviceAccessCapabilityService capabilityService) {
        this.service = service;
        this.capabilityService = capabilityService;
    }

    @GetMapping("/{terminalId}")
    public Result<DeviceRegistryVO> get(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId) {
        return Result.success(service.getInternal(tenantId, terminalId));
    }

    @GetMapping("/{terminalId}/access-capability")
    public Result<ControllerAccessCapabilityVO> getAccessCapability(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId) {
        return Result.success(capabilityService.get(tenantId, terminalId));
    }
}
