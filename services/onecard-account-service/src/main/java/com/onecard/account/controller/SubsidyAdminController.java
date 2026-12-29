package com.onecard.account.controller;

import com.onecard.account.dto.CreateSubsidyBatchDTO;
import com.onecard.account.dto.DecideSubsidyApprovalDTO;
import com.onecard.account.dto.SubsidyAdminQuery;
import com.onecard.account.service.SubsidyGrantService;
import com.onecard.account.vo.SubsidyBatchPageVO;
import com.onecard.account.vo.SubsidyBatchVO;
import com.onecard.account.vo.SubsidyRecipientPageVO;
import com.onecard.account.vo.SubsidyRecipientVO;
import com.onecard.account.vo.SubsidyScopeVO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@Tag(name = "补助发放", description = "按账户身份来源或指定账户建立收款人快照。批次需由两个不同管理员批准，获批后逐账户幂等入账。")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/account/v1/admin/subsidies")
public class SubsidyAdminController {
    private final SubsidyGrantService subsidies;

    public SubsidyAdminController(SubsidyGrantService subsidies) {
        this.subsidies = subsidies;
    }

    @GetMapping("/scopes")
    @Operation(summary = "查询可用补助范围", description = "返回当前有在用账户的身份来源和账户数量，供批次表单选择范围。")
    public Result<List<SubsidyScopeVO>> scopes() {
        return Result.success(subsidies.scopes());
    }

    @GetMapping
    @Operation(summary = "分页查询补助批次", description = "查询申请范围快照、预算、审批和入账进度。")
    public Result<SubsidyBatchPageVO> list(@Valid @ParameterObject @ModelAttribute SubsidyAdminQuery query) {
        return Result.success(subsidies.list(query));
    }

    @PostMapping
    @Operation(summary = "提交补助申请", description = "按身份来源或显式账户列表固定收款人快照。operationId 用于安全重试，批次创建后范围变化不会修改收款人。")
    public ResponseEntity<Result<SubsidyBatchVO>> create(
            @Valid @RequestBody CreateSubsidyBatchDTO request, JwtAuthenticationToken authentication) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.success(subsidies.create(request, actor(authentication))));
    }

    @PostMapping("/{batchId}/approvals")
    @Operation(summary = "批准或拒绝补助批次", description = "两个不同管理员批准后才能入账。驳回会终结批次，operationId 在相同决定重试时保持不变。")
    public Result<SubsidyBatchVO> decide(
            @PathVariable UUID batchId,
            @Valid @RequestBody DecideSubsidyApprovalDTO request,
            JwtAuthenticationToken authentication) {
        return Result.success(subsidies.decide(batchId, request, actor(authentication)));
    }

    @GetMapping("/{batchId}/recipients")
    @Operation(summary = "分页查询补助收款人", description = "返回创建批次时固定的账户清单及逐账户入账结果。")
    public Result<SubsidyRecipientPageVO> recipients(
            @PathVariable UUID batchId,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return Result.success(subsidies.recipients(batchId, page, size));
    }

    @PostMapping("/{batchId}/recipients/{accountId}/disbursements")
    @Operation(summary = "幂等发放单个账户补助", description = "每个收款账户使用由批次和账户 ID 派生的稳定 operationId。重复调用返回已入账结果，不重复增加余额。")
    public Result<SubsidyRecipientVO> disburse(
            @PathVariable UUID batchId,
            @PathVariable UUID accountId,
            JwtAuthenticationToken authentication) {
        return Result.success(subsidies.disburse(batchId, accountId, actor(authentication)));
    }

    private static String actor(JwtAuthenticationToken authentication) {
        String subject = authentication.getToken().getSubject();
        if (subject == null || subject.isBlank()) {
            throw new BizException("ACCESS_DENIED", "Authenticated administrator subject is missing");
        }
        return "user:" + subject;
    }
}
