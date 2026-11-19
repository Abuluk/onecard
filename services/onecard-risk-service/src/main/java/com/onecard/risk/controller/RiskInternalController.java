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
@RequestMapping("/api/risk/internal/v1")
@Validated
public class RiskInternalController {
    private final RiskDecisionService riskDecisionService;

    public RiskInternalController(RiskDecisionService riskDecisionService) {
        this.riskDecisionService = riskDecisionService;
    }

    @PostMapping("/decisions")
    public Result<RiskDecisionVO> evaluate(@Valid @RequestBody EvaluateRiskDTO request) {
        return Result.success(riskDecisionService.evaluate(request));
    }

    @PostMapping("/decisions/{operationId}/outcome")
    public Result<RiskDecisionVO> confirm(@PathVariable @NotBlank @Size(max = 128) String operationId,
            @Valid @RequestBody ConfirmRiskDTO request) {
        return Result.success(riskDecisionService.confirm(operationId, request));
    }

    @PostMapping("/rules")
    public Result<RiskRuleVersionVO> publish(@Valid @RequestBody PublishRiskRulesDTO request) {
        return Result.success(riskDecisionService.publish(request, caller()));
    }

    @PostMapping("/rules/{versionId}/rollback")
    public Result<RiskRuleVersionVO> rollback(@PathVariable @Min(1) long versionId,
            @NotBlank @Size(max = 256) @RequestParam String reason) {
        return Result.success(riskDecisionService.rollback(versionId, reason, caller()));
    }

    @PostMapping("/blacklist")
    public Result<BlacklistEntryVO> addBlacklist(@Valid @RequestBody AddBlacklistDTO request) {
        return Result.success(riskDecisionService.addBlacklist(request, caller()));
    }

    @PostMapping("/blacklist/{entryId}/revoke")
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
