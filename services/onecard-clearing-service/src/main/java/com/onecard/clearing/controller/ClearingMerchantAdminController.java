package com.onecard.clearing.controller;

import com.onecard.clearing.dto.ChangeClearingMerchantStatusDTO;
import com.onecard.clearing.dto.ClearingMerchantQuery;
import com.onecard.clearing.dto.CreateClearingMerchantDTO;
import com.onecard.clearing.dto.UpsertClearingMerchantTerminalDTO;
import com.onecard.clearing.service.ClearingMerchantService;
import com.onecard.clearing.vo.ClearingAdminAuditPageVO;
import com.onecard.clearing.vo.ClearingMerchantPageVO;
import com.onecard.clearing.vo.ClearingMerchantTerminalVO;
import com.onecard.clearing.vo.ClearingMerchantVO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@Tag(name = "餐券商户与窗口", description = "维护清算应结报表使用的 merchant/window 与设备 tenantId/terminalId 映射。")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/clearing/v1/admin/merchants")
public class ClearingMerchantAdminController {
    private final ClearingMerchantService merchants;

    public ClearingMerchantAdminController(ClearingMerchantService merchants) {
        this.merchants = merchants;
    }

    @GetMapping
    @Operation(summary = "分页查询餐券商户", description = "返回商户状态和有效窗口数。")
    public Result<ClearingMerchantPageVO> list(@Valid @ParameterObject @ModelAttribute ClearingMerchantQuery query) {
        return Result.success(merchants.list(query));
    }

    @PostMapping
    @Operation(summary = "登记商户及首个窗口", description = "一次登记商户并映射首个已注册 POS/车载终端。operationId 用于幂等重试。")
    public ResponseEntity<Result<ClearingMerchantVO>> create(
            @Valid @RequestBody CreateClearingMerchantDTO request, JwtAuthenticationToken authentication) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.success(merchants.create(request, actor(authentication))));
    }

    @GetMapping("/{merchantId}/terminals")
    @Operation(summary = "查询商户终端窗口", description = "列出映射到商户的所有 POS/车载终端及窗口状态。")
    public Result<List<ClearingMerchantTerminalVO>> terminals(
            @PathVariable @Size(max = 64) String merchantId) {
        return Result.success(merchants.terminals(merchantId));
    }

    @PutMapping("/{merchantId}/terminals")
    @Operation(summary = "保存商户终端窗口映射", description = "tenantId/terminalId 在清算库中只映射到一个收款商户。operationId 用于幂等重试。")
    public Result<ClearingMerchantTerminalVO> saveTerminal(
            @PathVariable @Size(max = 64) String merchantId,
            @Valid @RequestBody UpsertClearingMerchantTerminalDTO request,
            JwtAuthenticationToken authentication) {
        return Result.success(merchants.saveTerminal(merchantId, request, actor(authentication)));
    }

    @PatchMapping("/{merchantId}/status")
    @Operation(summary = "变更餐券商户状态", description = "暂停商户会同步暂停其窗口映射。恢复商户后需重新核验窗口。")
    public Result<ClearingMerchantVO> changeStatus(
            @PathVariable @Size(max = 64) String merchantId,
            @Valid @RequestBody ChangeClearingMerchantStatusDTO request,
            JwtAuthenticationToken authentication) {
        return Result.success(merchants.changeStatus(merchantId, request, actor(authentication)));
    }

    @GetMapping("/audit-records")
    @Operation(summary = "查询清算管理审计记录", description = "查询商户/窗口配置、餐券结算批次和线下付款凭证的审计记录。")
    public Result<ClearingAdminAuditPageVO> audit(
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return Result.success(merchants.audit(page, size));
    }

    private static String actor(JwtAuthenticationToken authentication) {
        String subject = authentication.getToken().getSubject();
        if (subject == null || subject.isBlank()) {
            throw new BizException("ACCESS_DENIED", "Authenticated administrator subject is missing");
        }
        return subject;
    }
}
