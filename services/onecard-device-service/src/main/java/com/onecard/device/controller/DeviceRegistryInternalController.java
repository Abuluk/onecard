package com.onecard.device.controller;

import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
@Tag(
        name = "设备内部查询",
        description = "供门禁、交易等获授权服务读取设备登记信息和门禁能力。该接口仅提供设备服务拥有的数据，不允许调用方修改设备登记。")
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
    @Operation(
            summary = "内部查询设备登记信息",
            description = "用途：为下游服务校验设备是否登记及读取设备类型、状态等信息。使用：传 tenantId 和 terminalId，通常由设备协议或门禁服务在业务处理前调用。")
    public Result<DeviceRegistryVO> get(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId) {
        return Result.success(service.getInternal(tenantId, terminalId));
    }

    @GetMapping("/{terminalId}/access-capability")
    @Operation(
            summary = "查询设备门禁能力",
            description = "用途：读取控制器支持的门禁功能声明。使用：门禁服务生成或下发权限快照前传 tenantId 和 terminalId 查询。")
    public Result<ControllerAccessCapabilityVO> getAccessCapability(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId) {
        return Result.success(capabilityService.get(tenantId, terminalId));
    }
}
