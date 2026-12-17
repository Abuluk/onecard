package com.onecard.device.controller;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
@Tag(
        name = "设备影子",
        description = "管理服务查询设备最新上报状态或更新期望状态。期望状态更新后，设备需要通过协议轮询或命令投递获取并回报实际状态。")
@RequestMapping("/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/shadow")
@Validated
public class DeviceShadowManagementController {

    private final DeviceShadowService service;

    public DeviceShadowManagementController(DeviceShadowService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(
            summary = "查询设备影子状态",
            description = "用途：读取服务端保存的设备期望状态和最近实际状态。使用：传 tenantId、terminalId，对照 desired 与 reported 判断设备配置是否收敛。")
    public Result<DeviceShadowVO> get(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId) {
        return Result.success(service.get(tenantId, terminalId));
    }

    @PutMapping("/desired")
    @Operation(
            summary = "更新设备期望状态",
            description = "用途：保存管理侧希望设备达到的配置或状态。使用：提交 DeviceShadowDesiredDTO，响应版本号用于后续设备确认和冲突检测。此接口只更新期望值，不代表设备已经应用。")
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
