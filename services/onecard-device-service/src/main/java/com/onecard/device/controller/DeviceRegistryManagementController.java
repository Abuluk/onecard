package com.onecard.device.controller;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.device.dto.RegisterDeviceDTO;
import com.onecard.device.dto.DeviceRegistryQuery;
import com.onecard.device.dto.SetDeviceOfflinePolicyDTO;
import com.onecard.device.dto.DeviceLifecycleDTO;
import com.onecard.device.dto.RotateDeviceCertificateDTO;
import com.onecard.device.service.DeviceRegistrationOutcome;
import com.onecard.device.service.DeviceRegistryService;
import com.onecard.device.service.DeviceOfflinePolicyService;
import com.onecard.device.vo.DeviceManagementVO;
import com.onecard.device.vo.DeviceRegistryPageVO;
import com.onecard.device.vo.DeviceOfflinePolicyConfigurationVO;
import com.onecard.device.vo.DeviceOfflinePolicyVO;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(
        name = "设备登记与生命周期",
        description = "管理服务负责设备登记、卡片离线策略及设备暂停、恢复、撤销和证书轮换。设备生命周期变更会校验操作者并生成审计记录。")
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
    @Operation(
            summary = "登记设备",
            description = "用途：为租户登记一个终端或控制器。使用：提交 RegisterDeviceDTO，保存返回的 terminalId 和设备激活材料，后续由设备使用协议入口激活。")
    public ResponseEntity<Result<DeviceManagementVO>> register(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @Valid @RequestBody RegisterDeviceDTO request) {
        DeviceRegistrationOutcome outcome = service.register(tenantId, request, callerClientId());
        HttpStatus status = outcome.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(Result.success(outcome.device()));
    }

    @GetMapping
    @Operation(summary = "分页查询设备登记", description = "按终端编号、设备类型和生命周期状态查询租户设备。")
    public Result<DeviceRegistryPageVO> list(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @Valid @org.springframework.web.bind.annotation.ModelAttribute DeviceRegistryQuery query) {
        return Result.success(service.list(tenantId, query));
    }

    @GetMapping("/{terminalId}")
    @Operation(
            summary = "查询设备管理信息",
            description = "用途：读取设备登记资料、状态和生命周期信息。使用：传 tenantId、terminalId。")
    public Result<DeviceManagementVO> get(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId) {
        return Result.success(service.get(tenantId, terminalId));
    }

    @PutMapping("/{terminalId}/cards/{cardId}/offline-policy")
    @Operation(
            summary = "配置设备卡片离线策略",
            description = "用途：设置某终端对指定卡片执行本地离线消费校验时采用的策略快照。使用：传设备和 cardId，并提交 SetDeviceOfflinePolicyDTO。该配置不代表终端离线扣款额度已获生产启用。")
    public Result<DeviceOfflinePolicyVO> setOfflinePolicy(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @PathVariable java.util.UUID cardId,
            @Valid @RequestBody SetDeviceOfflinePolicyDTO request) {
        return Result.success(offlinePolicies.set(tenantId, terminalId, cardId, request, callerClientId()));
    }

    @GetMapping("/{terminalId}/cards/{cardId}/offline-policy")
    @Operation(summary = "查询离线策略管理状态",
            description = "用途：读取卡片策略版本及资金预留状态，供管理员安全轮换策略。使用：传租户、终端和卡片 UUID；切换预留前需先结清或释放旧预留。")
    public Result<DeviceOfflinePolicyConfigurationVO> getOfflinePolicyConfiguration(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @PathVariable java.util.UUID cardId) {
        return Result.success(offlinePolicies.getConfiguration(tenantId, terminalId, cardId));
    }

    @PostMapping("/{terminalId}/suspend")
    @Operation(
            summary = "暂停设备",
            description = "用途：暂时禁止指定设备继续执行被暂停的设备业务。使用：提交 DeviceLifecycleDTO 和原因，可传 Idempotency-Key；重复请求应复用同一键。")
    public Result<DeviceManagementVO> suspend(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @RequestHeader(value = "Idempotency-Key", required = false) @NotBlank @Size(min = 8, max = 128)
            @Pattern(regexp = "^[A-Za-z0-9._:-]+$") String idempotencyKey,
            @Valid @RequestBody DeviceLifecycleDTO request) {
        return Result.success(service.suspend(tenantId, terminalId, idempotencyKey, request, callerClientId()));
    }

    @PostMapping("/{terminalId}/resume")
    @Operation(
            summary = "恢复设备",
            description = "用途：在暂停原因解除后恢复设备可用状态。使用：提交 DeviceLifecycleDTO 和 Idempotency-Key，先确认设备及其凭证仍有效。")
    public Result<DeviceManagementVO> resume(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @RequestHeader(value = "Idempotency-Key", required = false) @NotBlank @Size(min = 8, max = 128)
            @Pattern(regexp = "^[A-Za-z0-9._:-]+$") String idempotencyKey,
            @Valid @RequestBody DeviceLifecycleDTO request) {
        return Result.success(service.resume(tenantId, terminalId, idempotencyKey, request, callerClientId()));
    }

    @PostMapping("/{terminalId}/revoke")
    @Operation(
            summary = "撤销设备",
            description = "用途：永久撤销设备登记及其后续接入资格。使用：提交 DeviceLifecycleDTO 和 Idempotency-Key，确认设备身份或凭证泄露等撤销原因。")
    public Result<DeviceManagementVO> revoke(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @RequestHeader(value = "Idempotency-Key", required = false) @NotBlank @Size(min = 8, max = 128)
            @Pattern(regexp = "^[A-Za-z0-9._:-]+$") String idempotencyKey,
            @Valid @RequestBody DeviceLifecycleDTO request) {
        return Result.success(service.revoke(tenantId, terminalId, idempotencyKey, request, callerClientId()));
    }

    @PostMapping("/{terminalId}/certificate-rotation")
    @Operation(
            summary = "轮换设备证书",
            description = "用途：为设备启动证书轮换并生成后续设备交付流程。使用：提交 RotateDeviceCertificateDTO 和 Idempotency-Key，保存响应并跟踪设备确认状态。")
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
