package com.onecard.risk.controller;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.risk.dto.CreateRiskBlacklistEntryDTO;
import com.onecard.risk.dto.PublishRiskPolicyDTO;
import com.onecard.risk.dto.RiskOperationReasonDTO;
import com.onecard.risk.dto.RiskPageQuery;
import com.onecard.risk.service.RiskManagementService;
import com.onecard.risk.service.RiskPortalQueryService;
import com.onecard.risk.vo.RiskBlacklistEntryVO;
import com.onecard.risk.vo.RiskPageVO;
import com.onecard.risk.vo.RiskPolicyVO;
import com.onecard.risk.vo.SpendingLimitsVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@RequestMapping("/api/risk/v1")
@ConditionalOnProperty(name = "onecard.risk.api.enabled", havingValue = "true")
@Tag(name = "门户消费风控", description = "持卡人仅查询本账户，管理操作要求管理员和 onecard.risk.rules.manage scope。")
@SecurityScheme(name = "riskPortalBearer", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
@SecurityRequirement(name = "riskPortalBearer")
public class RiskPortalController {
    private final RiskPortalQueryService query;
    private final RiskManagementService management;

    public RiskPortalController(RiskPortalQueryService query, RiskManagementService management) {
        this.query = query;
        this.management = management;
    }

    @GetMapping("/me/limits")
    @Operation(summary = "查询我的消费限额与今日用量",
            description = "按登录账户和北京时间业务日读取实际生效的全局规则。剩余额度扣除已入账及待确认的风控占用，未发布规则时 data 为 null。")
    public Result<SpendingLimitsVO> limits(JwtAuthenticationToken authentication) {
        return Result.success(query.limits(accountId(authentication)));
    }

    @GetMapping("/admin/rules")
    @Operation(summary = "查询风控规则版本")
    public Result<RiskPageVO<RiskPolicyVO>> rules(@Valid @ParameterObject @ModelAttribute RiskPageQuery page) {
        return Result.success(query.rules(page));
    }

    @PostMapping("/admin/rules")
    @Operation(summary = "发布风控规则", description = "新版本全局生效，重试时复用 Idempotency-Key。")
    public Result<RiskPolicyVO> publish(
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 128) String operationId,
            @Valid @RequestBody PublishRiskPolicyDTO request, JwtAuthenticationToken authentication) {
        return Result.success(RiskPolicyVO.from(management.publish(operationId, request.toCommand(), actor(authentication))));
    }

    @PostMapping("/admin/rules/{versionId}/rollback")
    @Operation(summary = "从历史规则恢复", description = "以历史规则创建新的生效版本，重试时复用 Idempotency-Key。")
    public Result<RiskPolicyVO> rollback(
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 128) String operationId,
            @PathVariable @Min(1) long versionId, @Valid @RequestBody RiskOperationReasonDTO request,
            JwtAuthenticationToken authentication) {
        return Result.success(RiskPolicyVO.from(management.rollback(operationId, versionId, request.reason(), actor(authentication))));
    }

    @PostMapping("/admin/rules/drafts")
    @Operation(summary = "保存待启用的限额规则", description = "保存后可在规则列表选择启用。重试复用 Idempotency-Key。")
    public Result<RiskPolicyVO> saveDraft(
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 128) String operationId,
            @Valid @RequestBody PublishRiskPolicyDTO request, JwtAuthenticationToken authentication) {
        return Result.success(RiskPolicyVO.from(management.saveDraft(operationId, request.toCommand(), actor(authentication))));
    }

    @PostMapping("/admin/rules/{versionId}/activate")
    @Operation(summary = "启用指定版本的消费限额", description = "所选版本替换当前生效版本。重试复用 Idempotency-Key。")
    public Result<RiskPolicyVO> activate(
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 128) String operationId,
            @PathVariable @Min(1) long versionId, @Valid @RequestBody RiskOperationReasonDTO request,
            JwtAuthenticationToken authentication) {
        return Result.success(RiskPolicyVO.from(management.activate(operationId, versionId, request.reason(), actor(authentication))));
    }

    @GetMapping("/admin/blacklist")
    @Operation(summary = "分页查询消费黑名单")
    public Result<RiskPageVO<RiskBlacklistEntryVO>> blacklist(
            @Valid @ParameterObject @ModelAttribute RiskPageQuery page, @RequestParam(required = false) UUID subjectId) {
        return Result.success(query.blacklist(page, subjectId));
    }

    @PostMapping("/admin/blacklist")
    @Operation(summary = "将账户或卡片加入消费黑名单", description = "重试时复用 Idempotency-Key。")
    public Result<RiskBlacklistEntryVO> add(
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 128) String operationId,
            @Valid @RequestBody CreateRiskBlacklistEntryDTO request, JwtAuthenticationToken authentication) {
        return Result.success(RiskBlacklistEntryVO.from(
                management.addBlacklist(operationId, request.toCommand(), actor(authentication)), Instant.now()));
    }

    @PostMapping("/admin/blacklist/{entryId}/revoke")
    @Operation(summary = "撤销消费黑名单记录", description = "保留记录及撤销原因，重试时复用 Idempotency-Key。")
    public Result<Void> revoke(
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 128) String operationId,
            @PathVariable UUID entryId, @Valid @RequestBody RiskOperationReasonDTO request,
            JwtAuthenticationToken authentication) {
        management.revokeBlacklist(operationId, entryId, request.reason(), actor(authentication));
        return Result.success(null);
    }

    private static UUID accountId(JwtAuthenticationToken authentication) {
        try {
            return UUID.fromString(authentication.getToken().getSubject());
        } catch (IllegalArgumentException exception) {
            throw new BizException("INVALID_ACCOUNT_SUBJECT", "Authenticated subject is not a valid account identifier");
        }
    }

    private static String actor(JwtAuthenticationToken authentication) {
        return "user:" + authentication.getToken().getSubject();
    }
}
