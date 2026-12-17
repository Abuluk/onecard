package com.onecard.device.controller;

import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
@Tag(
        name = "设备连接状态",
        description = "管理侧读取设备最新连接状态及最近心跳时间，用于判断终端是否在线。")
@RequestMapping("/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/connection")
@Validated
public class DeviceConnectionManagementController {

    private final DeviceHeartbeatService service;

    public DeviceConnectionManagementController(DeviceHeartbeatService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(
            summary = "查询设备连接状态",
            description = "用途：读取指定设备的连接/心跳状态。使用：传 tenantId 和 terminalId；状态是设备最近一次服务端观测结果，不替代实时链路探测。")
    public Result<DeviceConnectionVO> getConnection(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId) {
        return Result.success(service.getConnection(tenantId, terminalId));
    }
}
