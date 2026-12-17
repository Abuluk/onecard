package com.onecard.device.controller;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.device.dto.CreateDeviceCommandDTO;
import com.onecard.device.service.DeviceCommandOutcome;
import com.onecard.device.service.DeviceCommandService;
import com.onecard.device.vo.DeviceCommandDeliveryVO;
import com.onecard.device.vo.DeviceCommandManagementVO;
import com.onecard.device.vo.DeviceCommandStatusVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@Tag(
        name = "设备命令管理",
        description = "管理服务向设备创建、查询、取消命令并检查投递记录。设备命令为异步处理，受理响应不代表终端已执行。")
@RequestMapping("/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/commands")
@Validated
public class DeviceCommandManagementController {

    private final DeviceCommandService service;

    public DeviceCommandManagementController(DeviceCommandService service) {
        this.service = service;
    }

    @PostMapping
    @Operation(
            summary = "向设备创建命令",
            description = "用途：给指定设备下发远程管理或业务命令。使用：提交 CreateDeviceCommandDTO，可传 Idempotency-Key 保证网络重试不重复创建。保存 commandId 后查询状态和投递记录。")
    public ResponseEntity<Result<DeviceCommandManagementVO>> create(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @RequestHeader(value = "Idempotency-Key", required = false) @NotBlank @Size(min = 8, max = 128)
            @Pattern(regexp = "^[A-Za-z0-9._:-]+$") String idempotencyKey,
            @Valid @RequestBody CreateDeviceCommandDTO request) {
        DeviceCommandOutcome outcome = service.create(tenantId, terminalId, idempotencyKey, request, callerClientId());
        HttpStatus status = outcome.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(Result.success(outcome.command()));
    }

    @GetMapping("/{commandId}")
    @Operation(
            summary = "查询设备命令状态",
            description = "用途：读取命令生命周期状态及设备处理结果。使用：传入创建命令时返回的 commandId。命令创建成功不等同于设备执行成功。")
    public Result<DeviceCommandStatusVO> getStatus(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @PathVariable java.util.UUID commandId) {
        return Result.success(service.getStatus(tenantId, terminalId, commandId));
    }

    @GetMapping("/{commandId}/deliveries")
    @Operation(
            summary = "查询设备命令投递记录",
            description = "用途：查看命令发送给设备的投递尝试和确认记录。使用：与命令状态查询配合排查离线、重试或设备未确认问题。")
    public Result<List<DeviceCommandDeliveryVO>> getDeliveries(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @PathVariable java.util.UUID commandId) {
        return Result.success(service.getDeliveries(tenantId, terminalId, commandId));
    }

    @PostMapping("/{commandId}/cancel")
    @Operation(
            summary = "取消设备命令",
            description = "用途：取消尚未完成且仍允许撤销的设备命令。使用：传 tenantId、terminalId 和 commandId。若设备已执行，取消请求不能反向撤销设备动作。")
    public Result<DeviceCommandManagementVO> cancel(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @PathVariable java.util.UUID commandId) {
        return Result.success(service.cancel(tenantId, terminalId, commandId, callerClientId()));
    }

    private static String callerClientId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
            String clientId = jwtAuthentication.getToken().getClaimAsString("azp");
            if (clientId != null && !clientId.isBlank()) return clientId;
        }
        throw new BizException("ACCESS_DENIED", "Device command caller identity is missing");
    }
}
