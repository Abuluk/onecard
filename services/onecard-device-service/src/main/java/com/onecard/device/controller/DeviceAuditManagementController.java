package com.onecard.device.controller;

import com.onecard.common.result.Result;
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
@RequestMapping("/api/device/management/v1/tenants/{tenantId}/devices")
@Validated
public class DeviceAuditManagementController {

    private final DeviceAuditQueryService service;

    public DeviceAuditManagementController(DeviceAuditQueryService service) {
        this.service = service;
    }

    @GetMapping("/{terminalId}/audit-events")
    public Result<DeviceAuditEventPageVO> listAuditEvents(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$")
            String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$")
            String terminalId,
            @Valid @ModelAttribute DeviceAuditEventQuery query) {
        return Result.success(service.listForDevice(tenantId, terminalId, query));
    }
}
