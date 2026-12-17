package com.onecard.access.controller;

import com.onecard.access.service.AccessSigningKeyRotationService;
import com.onecard.access.service.AccessSigningKeyRotationException;
import com.onecard.access.vo.AccessSigningKeyRotationVO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@Tag(
        name = "门禁签名密钥轮换",
        description = "门禁服务管理签名密钥轮换流程。创建轮换后，配套设备命令负责向控制器下发轮换信息，需持续查询轮换状态并确认设备结果。")
@RequestMapping("/api/access/management/v1/tenants/{tenantId}/signing-key-rotations")
@ConditionalOnProperty(name = "onecard.access.signing-key-rotation.enabled", havingValue = "true")
@Validated
public class AccessSigningKeyRotationController {

    private final AccessSigningKeyRotationService rotationService;

    public AccessSigningKeyRotationController(AccessSigningKeyRotationService rotationService) {
        this.rotationService = rotationService;
    }

    @PostMapping
    @Operation(
            summary = "启动门禁签名密钥轮换",
            description = "用途：为租户启动一项受审计的签名密钥轮换操作。使用：提交轮换请求并保存返回的 rotationId，之后通过状态接口跟踪设备同步和轮换完成情况。")
    public ResponseEntity<Result<AccessSigningKeyRotationVO>> start(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(min = 8, max = 128)
            @Pattern(regexp = "^[A-Za-z0-9._:-]+$") String idempotencyKey) {
        AccessSigningKeyRotationVO rotation = rotationService.start(tenantId, idempotencyKey, actorId());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Result.success(rotation));
    }

    @GetMapping("/{rotationId}")
    @Operation(
            summary = "查询密钥轮换状态",
            description = "用途：检查指定 rotationId 的执行状态、关联命令及设备确认情况。使用：启动轮换后轮询，设备确认前不应将其视为完成。")
    public Result<AccessSigningKeyRotationVO> get(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable UUID rotationId) {
        AccessSigningKeyRotationVO rotation = rotationService.find(tenantId, rotationId);
        if (rotation == null) {
            throw new AccessSigningKeyRotationException("NOT_FOUND", HttpStatus.NOT_FOUND,
                    "Signing key rotation was not found");
        }
        return Result.success(rotation);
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
        throw new BizException("ACCESS_DENIED", "Signing key rotation caller identity is missing");
    }
}
