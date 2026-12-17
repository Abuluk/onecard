package com.onecard.risk.controller;

import com.onecard.common.result.Result;
import com.onecard.risk.api.dto.AddBlacklistDTO;
import com.onecard.risk.api.dto.BlacklistEntryVO;
import com.onecard.risk.api.dto.PublishRiskRulesDTO;
import com.onecard.risk.api.dto.RiskRuleVersionVO;
import com.onecard.risk.api.dto.RiskChangeReasonDTO;
import com.onecard.risk.service.RiskManagementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(
        name = "风控管理",
        description = "风控管理人员使用的规则版本和黑名单接口。写请求必须提供 Idempotency-Key，重试时复用原键，变更原因与操作者用于审计。")
@RequestMapping("/api/risk/internal/v2")
@Validated
public class RiskManagementController {
    private final RiskManagementService service;

    public RiskManagementController(RiskManagementService service) {
        this.service = service;
    }

    @PostMapping("/rules")
    @Operation(
            summary = "发布风控规则版本",
            description = "用途：创建并发布一版风控规则。使用：传 Idempotency-Key 和 PublishRiskRulesDTO，保存响应的版本 ID 便于追踪或回滚。")
    public Result<RiskRuleVersionVO> publish(@RequestHeader("Idempotency-Key") @NotBlank @Size(max = 128) String operationId,
            @Valid @RequestBody PublishRiskRulesDTO request) {
        return Result.success(service.publish(operationId, request, caller()));
    }

    @PostMapping("/rules/{versionId}/rollback")
    @Operation(
            summary = "回滚风控规则",
            description = "用途：将风控规则切回指定历史版本。使用：传 Idempotency-Key、versionId 和包含回滚原因的 RiskChangeReasonDTO。")
    public Result<RiskRuleVersionVO> rollback(@RequestHeader("Idempotency-Key") @NotBlank @Size(max = 128) String operationId,
            @PathVariable @Min(1) long versionId, @Valid @RequestBody RiskChangeReasonDTO request) {
        return Result.success(service.rollback(operationId, versionId, request.reason(), caller()));
    }

    @PostMapping("/blacklist")
    @Operation(
            summary = "新增黑名单记录",
            description = "用途：将支持的风险对象加入黑名单。使用：传 Idempotency-Key 和 AddBlacklistDTO，按对象类型填写对应业务标识。")
    public Result<BlacklistEntryVO> add(@RequestHeader("Idempotency-Key") @NotBlank @Size(max = 128) String operationId,
            @Valid @RequestBody AddBlacklistDTO request) {
        return Result.success(service.addBlacklist(operationId, request, caller()));
    }

    @PostMapping("/blacklist/{entryId}/revoke")
    @Operation(
            summary = "撤销黑名单记录",
            description = "用途：撤销指定 entryId 对应的黑名单记录。使用：传 Idempotency-Key 和包含撤销原因的 RiskChangeReasonDTO。")
    public Result<Void> revoke(@RequestHeader("Idempotency-Key") @NotBlank @Size(max = 128) String operationId,
            @PathVariable UUID entryId, @Valid @RequestBody RiskChangeReasonDTO request) {
        service.revokeBlacklist(operationId, entryId, request.reason(), caller());
        return Result.success(null);
    }

    private static String caller() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwt) {
            String subject = jwt.getToken().getSubject();
            if (subject != null && !subject.isBlank()) return "user:" + subject;
        }
        throw new IllegalStateException("Authenticated management user is missing from the request context");
    }
}
