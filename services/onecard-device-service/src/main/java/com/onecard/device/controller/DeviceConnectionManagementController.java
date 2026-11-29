package com.onecard.device.controller;

import com.onecard.common.result.Result;
import com.onecard.device.service.DeviceHeartbeatService;
import com.onecard.device.vo.DeviceConnectionVO;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/connection")
@Validated
public class DeviceConnectionManagementController {

    private final DeviceHeartbeatService service;

    public DeviceConnectionManagementController(DeviceHeartbeatService service) {
        this.service = service;
    }

    @GetMapping
    public Result<DeviceConnectionVO> getConnection(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId) {
        return Result.success(service.getConnection(tenantId, terminalId));
    }
}
