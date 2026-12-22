package com.onecard.access.controller;

import com.onecard.access.convert.AccessDoorPolicyConvert;
import com.onecard.access.dto.DoorAssetDTO;
import com.onecard.access.dto.DoorRetirementDTO;
import com.onecard.access.dto.DoorAssetQuery;
import com.onecard.access.dto.DoorPolicyDTO;
import com.onecard.access.entity.DoorType;
import com.onecard.access.service.DoorPolicyService;
import com.onecard.access.vo.DoorAssetVO;
import com.onecard.access.vo.DoorAssetPageVO;
import com.onecard.access.vo.DoorPolicyPageVO;
import com.onecard.access.vo.DoorPolicyAuditPageVO;
import com.onecard.access.vo.DoorPolicyVO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

@RestController
@Tag(
        name = "门禁资产与策略",
        description = "使用 Bearer Token 按租户维护门禁资产和策略。浏览器管理员需有 onecard-admin 角色且 tenantId 与本地配置租户一致。典型顺序为保存门资产、创建策略草稿、核对策略版本后发布，策略停用时按版本撤销。")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/access/management/v1/tenants/{tenantId}")
@ConditionalOnProperty(name = "onecard.access.door-policy.management.enabled", havingValue = "true")
@Validated
public class DoorPolicyManagementController {

    private final DoorPolicyService service;

    public DoorPolicyManagementController(DoorPolicyService service) {
        this.service = service;
    }

    @GetMapping("/doors")
    @Operation(summary = "查询门禁资产", description = "按租户返回门资产、控制器信息和审批状态。")
    public Result<List<DoorAssetVO>> listDoors(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId) {
        return Result.success(service.listAssets(tenantId));
    }

    @GetMapping("/doors/page")
    @Operation(summary = "分页检索门禁资产", description = "按门编号、区域、设备编号或控制器型号搜索门点，并按资产状态筛选。页码从 0 开始，单页最多 100 条。")
    public Result<DoorAssetPageVO> pageDoors(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @RequestParam(required = false) @Size(max = 128) String search,
            @RequestParam(required = false) com.onecard.access.dto.DoorAssetStatus status,
            @RequestParam(required = false) @Size(max = 128) String deviceId,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "12") @Min(1) @Max(100) int size) {
        return Result.success(service.listAssets(tenantId, new DoorAssetQuery(search, status, deviceId, page, size)));
    }

    @GetMapping("/devices/{deviceId}/doors")
    @Operation(summary = "分页查询设备关联门点")
    public Result<DoorAssetPageVO> deviceDoors(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String deviceId,
            @RequestParam(required = false) @Size(max = 128) String search,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "12") @Min(1) @Max(100) int size) {
        return Result.success(service.listAssets(tenantId,
                new DoorAssetQuery(search, null, deviceId, page, size)));
    }

    @GetMapping("/door-policies")
    @Operation(summary = "分页查询门禁策略", description = "按租户、门类型和安全区域查询各策略版本及发布状态。")
    public Result<DoorPolicyPageVO> listPolicies(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @RequestParam(required = false) DoorType doorType,
            @RequestParam(required = false) @Size(max = 128) String securityZone,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return Result.success(service.listPolicies(tenantId, doorType, securityZone, page, size));
    }

    @GetMapping("/door-policy-audit-records")
    @Operation(summary = "分页查询门禁策略操作审计", description = "查询限定租户的门资产和策略修改记录，包含哈希链校验字段及操作载荷。")
    public Result<DoorPolicyAuditPageVO> listPolicyAuditEvents(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return Result.success(service.listPolicyAuditEvents(tenantId, page, size));
    }

    @PutMapping("/doors/{doorId}")
    @Operation(
            summary = "登记或更新门资产",
            description = "用途：保存指定门的类型、安全区域和资产信息。使用：传 tenantId、doorId、securityZone 及 DoorAssetDTO；策略按门类型和安全区域匹配。")
    public Result<DoorAssetVO> saveDoorAsset(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String doorId,
            @RequestParam @NotBlank @Size(max = 128) String securityZone,
            @Valid @RequestBody DoorAssetDTO request) {
        var asset = AccessDoorPolicyConvert.toAsset(tenantId, doorId, securityZone, request);
        return Result.success(AccessDoorPolicyConvert.toAssetVO(service.saveDoorAsset(asset, actorId())));
    }

    @PostMapping("/doors/{doorId}/retirement")
    @Operation(summary = "退役门点")
    public Result<DoorAssetVO> retireDoor(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String doorId,
            @Valid @RequestBody(required = false) DoorRetirementDTO request) {
        String reason = request == null ? null : request.reason();
        return Result.success(AccessDoorPolicyConvert.toAssetVO(service.retireDoorAsset(tenantId, doorId, reason, actorId())));
    }

    @PostMapping("/door-policies")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(
            summary = "创建门禁策略草稿",
            description = "用途：创建未发布的门禁策略版本。使用：传 Idempotency-Key 和 DoorPolicyDTO，先保存草稿并检查响应中的策略版本，再调用发布接口。")
    @ApiResponse(responseCode = "201", description = "门禁策略草稿已创建或幂等重放")
    public Result<DoorPolicyVO> saveDraft(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(min = 8, max = 128)
            @Pattern(regexp = "^[A-Za-z0-9._:-]+$") String idempotencyKey,
            @Valid @RequestBody DoorPolicyDTO request) {
        var draft = AccessDoorPolicyConvert.toPolicy(tenantId, request);
        DoorPolicyVO response = AccessDoorPolicyConvert.toPolicyVO(
                service.saveDraft(draft, idempotencyKey, actorId()));
        return Result.success(response);
    }

    @PutMapping("/door-policies/{doorType}/{securityZone}/{policyVersion}/publication")
    @Operation(
            summary = "发布门禁策略版本",
            description = "用途：使指定租户、门类型和安全区域的策略版本生效。使用：传入草稿返回的 policyVersion 及策略键值。发布后可排队向相关门下发权限快照。")
    public Result<DoorPolicyVO> publish(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable DoorType doorType,
            @PathVariable @NotBlank @Size(max = 128) String securityZone,
            @PathVariable @Positive long policyVersion) {
        return Result.success(AccessDoorPolicyConvert.toPolicyVO(
                service.publish(tenantId, doorType, securityZone, policyVersion, actorId())));
    }

    @PutMapping("/door-policies/{doorType}/{securityZone}/{policyVersion}/revocation")
    @Operation(
            summary = "撤销门禁策略版本",
            description = "用途：撤销指定门禁策略版本。使用：按 tenantId、doorType、securityZone 和 policyVersion 精确定位版本；撤销后按实际策略重新生成并下发设备快照。")
    public Result<Void> revoke(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable DoorType doorType,
            @PathVariable @NotBlank @Size(max = 128) String securityZone,
            @PathVariable @Positive long policyVersion) {
        service.revoke(tenantId, doorType, securityZone, policyVersion, actorId());
        return Result.success(null);
    }

    private static String actorId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
            var token = jwtAuthentication.getToken();
            String operator = token.getClaimAsString("operator_id");
            if (operator != null && !operator.isBlank()) return operator;
            String subject = token.getSubject();
            if (subject != null && !subject.isBlank()) return subject;
            String caller = token.getClaimAsString("azp");
            if (caller != null && !caller.isBlank()) return caller;
        }
        throw new BizException("ACCESS_DENIED", "Door policy caller identity is missing");
    }
}
