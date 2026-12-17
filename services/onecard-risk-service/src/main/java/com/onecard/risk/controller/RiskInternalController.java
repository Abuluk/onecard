package com.onecard.risk.controller;

import com.onecard.common.result.Result;
import com.onecard.risk.api.dto.AddBlacklistDTO;
import com.onecard.risk.api.dto.BlacklistEntryVO;
import com.onecard.risk.api.dto.ConfirmRiskDTO;
import com.onecard.risk.api.dto.EvaluateRiskDTO;
import com.onecard.risk.api.dto.PublishRiskRulesDTO;
import com.onecard.risk.api.dto.RiskDecisionVO;
import com.onecard.risk.api.dto.RiskRuleVersionVO;
import com.onecard.risk.service.RiskDecisionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.util.UUID;

@RestController
@Tag(
        name = "风控服务调用",
        description = "交易服务内部调用的风险评估和结果确认接口。规则与黑名单管理接口也在此版本提供，写操作由授权调用方发起并保留业务标识。")
@RequestMapping("/api/risk/internal/v1")
@Validated
public class RiskInternalController {
    private final RiskDecisionService riskDecisionService;

    public RiskInternalController(RiskDecisionService riskDecisionService) {
        this.riskDecisionService = riskDecisionService;
    }

    @PostMapping("/decisions")
    @Operation(
            summary = "评估交易风险",
            description = "用途：根据账户、卡片、金额、交易模式和时间计算风险决定。使用：由交易服务在扣款前提交 EvaluateRiskDTO，并按 PASS、REJECT 或 NEED_REVIEW 处理。风控未明确通过时不可继续扣款。")
    public Result<RiskDecisionVO> evaluate(@Valid @RequestBody EvaluateRiskDTO request) {
        return Result.success(riskDecisionService.evaluate(request));
    }

    @PostMapping("/decisions/{operationId}/outcome")
    @Operation(
            summary = "确认交易风险结果",
            description = "用途：把账户扣款成功或失败的结果反馈给风控服务，完成或释放已预留的风险额度。使用：operationId 沿用原风险评估标识，正文提交 ConfirmRiskDTO。")
    public Result<RiskDecisionVO> confirm(@PathVariable @NotBlank @Size(max = 128) String operationId,
            @Valid @RequestBody ConfirmRiskDTO request) {
        return Result.success(riskDecisionService.confirm(operationId, request));
    }

    @PostMapping("/rules")
    @Operation(
            summary = "发布风控规则",
            description = "用途：发布新的规则版本供后续交易评估使用。使用：提交 PublishRiskRulesDTO，并保存响应中的版本 ID 以供审计和回滚。")
    public Result<RiskRuleVersionVO> publish(@Valid @RequestBody PublishRiskRulesDTO request) {
        return Result.success(riskDecisionService.publish(request, caller()));
    }

    @PostMapping("/rules/{versionId}/rollback")
    @Operation(
            summary = "回滚风控规则版本",
            description = "用途：将当前规则恢复到指定历史版本。使用：传入 versionId 和非空 reason，变更会记录调用方身份。")
    public Result<RiskRuleVersionVO> rollback(@PathVariable @Min(1) long versionId,
            @NotBlank @Size(max = 256) @RequestParam String reason) {
        return Result.success(riskDecisionService.rollback(versionId, reason, caller()));
    }

    @PostMapping("/blacklist")
    @Operation(
            summary = "添加风控黑名单",
            description = "用途：新增一条风险拦截对象记录。使用：提交 AddBlacklistDTO，按业务规则填写对象标识、适用范围和原因。")
    public Result<BlacklistEntryVO> addBlacklist(@Valid @RequestBody AddBlacklistDTO request) {
        return Result.success(riskDecisionService.addBlacklist(request, caller()));
    }

    @PostMapping("/blacklist/{entryId}/revoke")
    @Operation(
            summary = "撤销黑名单记录",
            description = "用途：使指定黑名单记录不再参与后续风险评估。使用：传入 entryId 和撤销 reason，撤销行为会被审计。")
    public Result<Void> revokeBlacklist(@PathVariable UUID entryId,
            @NotBlank @Size(max = 256) @RequestParam String reason) {
        riskDecisionService.revokeBlacklist(entryId, reason, caller());
        return Result.success(null);
    }

    private static String caller() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
            String caller = jwtAuthentication.getToken().getClaimAsString("azp");
            if (caller != null && !caller.isBlank()) return caller;
        }
        throw new IllegalStateException("Authenticated service caller is missing from the request context");
    }
}
