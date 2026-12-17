package com.onecard.device.controller;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.onecard.device.api.dto.ControllerAccessCapabilityVO;
import com.onecard.device.dto.ControllerAccessCapabilityDTO;
import com.onecard.device.service.DeviceAccessCapabilityService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(
        name = "设备门禁能力",
        description = "记录设备/控制器支持的门禁能力，供门禁服务在创建权限快照和下发命令时确定兼容能力。")
@RequestMapping("/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/access-capability")
@ConditionalOnProperty(name = {"onecard.device.registry.enabled",
        "onecard.device.access-capability.management-enabled"}, havingValue = "true")
@Validated
public class DeviceAccessCapabilityManagementController {

    private final DeviceAccessCapabilityService service;

    public DeviceAccessCapabilityManagementController(DeviceAccessCapabilityService service) {
        this.service = service;
    }

    @PutMapping
    @Operation(
            summary = "登记设备门禁能力",
            description = "用途：更新指定设备的控制器门禁能力声明。使用：传 tenantId、terminalId 和 ControllerAccessCapabilityDTO，门禁服务读取后据此生成兼容的快照与设备命令。")
    public Result<ControllerAccessCapabilityVO> record(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @Valid @RequestBody ControllerAccessCapabilityDTO request) {
        return Result.success(service.record(tenantId, terminalId, request, callerClientId()));
    }

    private static String callerClientId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
            var token = jwtAuthentication.getToken();
            String operator = token.getClaimAsString("operator_id");
            if (operator != null && !operator.isBlank()) return operator;
            String subject = token.getSubject();
            if (subject != null && !subject.isBlank()) return subject;
            String clientId = token.getClaimAsString("azp");
            if (clientId != null && !clientId.isBlank()) return clientId;
        }
        throw new BizException("ACCESS_DENIED", "Device capability assessor identity is missing");
    }
}
