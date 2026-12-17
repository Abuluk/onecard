package com.onecard.device.controller;

import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.onecard.device.dto.DeviceAuditEventQuery;
import com.onecard.device.service.DeviceAuditQueryService;
import com.onecard.device.vo.DeviceAuditEventPageVO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(
        name = "设备审计查询",
        description = "管理侧只读查询指定租户设备的登记、连接、命令和状态变化审计事件。")
@RequestMapping("/api/device/management/v1/tenants/{tenantId}/devices")
@Validated
public class DeviceAuditManagementController {

    private final DeviceAuditQueryService service;

    public DeviceAuditManagementController(DeviceAuditQueryService service) {
        this.service = service;
    }

    @GetMapping("/{terminalId}/audit-events")
    @Operation(
            summary = "查询设备审计事件",
            description = "用途：排查指定设备的管理操作和运行状态变化。使用：传 tenantId、terminalId 及分页/时间筛选条件读取审计事件。")
    public Result<DeviceAuditEventPageVO> listAuditEvents(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$")
            String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$")
            String terminalId,
            @Valid @ModelAttribute DeviceAuditEventQuery query) {
        return Result.success(service.listForDevice(tenantId, terminalId, query));
    }
}
