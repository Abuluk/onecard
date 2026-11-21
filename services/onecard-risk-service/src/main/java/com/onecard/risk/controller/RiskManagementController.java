package com.onecard.risk.controller;

import com.onecard.common.result.Result;
import com.onecard.risk.api.dto.AddBlacklistDTO;
import com.onecard.risk.api.dto.BlacklistEntryVO;
import com.onecard.risk.api.dto.PublishRiskRulesDTO;
import com.onecard.risk.api.dto.RiskRuleVersionVO;
import com.onecard.risk.api.dto.RiskChangeReasonDTO;
import com.onecard.risk.service.RiskManagementService;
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
@RequestMapping("/api/risk/internal/v2")
@Validated
public class RiskManagementController {
    private final RiskManagementService service;

    public RiskManagementController(RiskManagementService service) {
        this.service = service;
    }

    @PostMapping("/rules")
    public Result<RiskRuleVersionVO> publish(@RequestHeader("Idempotency-Key") @NotBlank @Size(max = 128) String operationId,
            @Valid @RequestBody PublishRiskRulesDTO request) {
        return Result.success(service.publish(operationId, request, caller()));
    }

    @PostMapping("/rules/{versionId}/rollback")
    public Result<RiskRuleVersionVO> rollback(@RequestHeader("Idempotency-Key") @NotBlank @Size(max = 128) String operationId,
            @PathVariable @Min(1) long versionId, @Valid @RequestBody RiskChangeReasonDTO request) {
        return Result.success(service.rollback(operationId, versionId, request.reason(), caller()));
    }

    @PostMapping("/blacklist")
    public Result<BlacklistEntryVO> add(@RequestHeader("Idempotency-Key") @NotBlank @Size(max = 128) String operationId,
            @Valid @RequestBody AddBlacklistDTO request) {
        return Result.success(service.addBlacklist(operationId, request, caller()));
    }

    @PostMapping("/blacklist/{entryId}/revoke")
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
