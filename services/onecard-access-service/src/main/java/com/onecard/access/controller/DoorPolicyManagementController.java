package com.onecard.access.controller;

import com.onecard.access.convert.AccessDoorPolicyConvert;
import com.onecard.access.dto.DoorAssetDTO;
import com.onecard.access.dto.DoorPolicyDTO;
import com.onecard.access.entity.DoorType;
import com.onecard.access.service.DoorPolicyService;
import com.onecard.access.vo.DoorAssetVO;
import com.onecard.access.vo.DoorPolicyVO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(
        name = "门禁资产与策略",
        description = "按租户维护门禁资产和门禁策略。典型顺序为保存门资产、创建策略草稿、核对策略版本后发布，策略停用时按版本撤销。")
@RequestMapping("/api/access/management/v1/tenants/{tenantId}")
@ConditionalOnProperty(name = "onecard.access.door-policy.management.enabled", havingValue = "true")
@Validated
public class DoorPolicyManagementController {

    private final DoorPolicyService service;

    public DoorPolicyManagementController(DoorPolicyService service) {
        this.service = service;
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

    @PostMapping("/door-policies")
    @Operation(
            summary = "创建门禁策略草稿",
            description = "用途：创建未发布的门禁策略版本。使用：传 Idempotency-Key 和 DoorPolicyDTO，先保存草稿并检查响应中的策略版本，再调用发布接口。")
    public ResponseEntity<Result<DoorPolicyVO>> saveDraft(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(min = 8, max = 128)
            @Pattern(regexp = "^[A-Za-z0-9._:-]+$") String idempotencyKey,
            @Valid @RequestBody DoorPolicyDTO request) {
        var draft = AccessDoorPolicyConvert.toPolicy(tenantId, request);
        DoorPolicyVO response = AccessDoorPolicyConvert.toPolicyVO(
                service.saveDraft(draft, idempotencyKey, actorId()));
        return ResponseEntity.status(201).body(Result.success(response));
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
