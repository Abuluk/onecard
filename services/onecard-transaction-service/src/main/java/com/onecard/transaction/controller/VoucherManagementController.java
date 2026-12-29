package com.onecard.transaction.controller;

import com.onecard.common.result.Result;
import com.onecard.transaction.dto.CreateVoucherCampaignDTO;
import com.onecard.transaction.dto.DecideVoucherApprovalDTO;
import com.onecard.transaction.dto.UpdateVoucherCampaignStatusDTO;
import com.onecard.transaction.service.VoucherManagementService;
import com.onecard.transaction.service.VoucherRedemptionService;
import com.onecard.transaction.vo.VoucherApprovalPageVO;
import com.onecard.transaction.vo.VoucherCampaignPageVO;
import com.onecard.transaction.vo.VoucherCampaignVO;
import com.onecard.transaction.vo.VoucherRedemptionPageVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@RestController
@Validated
@ConditionalOnProperty(name = "onecard.transaction.api.enabled", havingValue = "true")
@Tag(name = "餐券管理", description = "餐券方案、部门审批和状态管理。")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/transactions/v1/admin/vouchers")
public class VoucherManagementController {
    private final VoucherManagementService vouchers;
    private final VoucherRedemptionService redemptions;

    public VoucherManagementController(VoucherManagementService vouchers, VoucherRedemptionService redemptions) {
        this.vouchers = vouchers;
        this.redemptions = redemptions;
    }

    @GetMapping("/campaigns")
    @Operation(summary = "分页查询餐券方案", description = "按方案名称、编号、适用对象、场景和状态筛选。")
    public Result<VoucherCampaignPageVO> campaigns(
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) @Size(max = 128) String search,
            @RequestParam(required = false) @Size(max = 16) String status) {
        return Result.success(vouchers.campaigns(page, size, search, status));
    }

    @PostMapping("/campaigns")
    @Operation(summary = "创建餐券方案", description = "operationId 用于幂等重试。填写审批部门时同时提交审批申请，未填写时保存为草稿。")
    public Result<VoucherCampaignVO> create(@Valid @RequestBody CreateVoucherCampaignDTO request,
            JwtAuthenticationToken authentication) {
        return Result.success(vouchers.create(request, actor(authentication)));
    }

    @PatchMapping("/campaigns/{campaignId}/status")
    @Operation(summary = "启用或暂停餐券方案", description = "目标状态为 ACTIVE 或 PAUSED。待审批方案需先完成审批。")
    public Result<VoucherCampaignVO> changeStatus(@PathVariable @Size(max = 64) String campaignId,
            @Valid @RequestBody UpdateVoucherCampaignStatusDTO request, JwtAuthenticationToken authentication) {
        return Result.success(vouchers.changeStatus(campaignId, request, actor(authentication)));
    }

    @GetMapping("/approvals")
    @Operation(summary = "分页查询餐券审批申请", description = "按提交时间倒序返回审批队列。")
    public Result<VoucherApprovalPageVO> approvals(
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return Result.success(vouchers.approvals(page, size));
    }

    @GetMapping("/redemptions")
    @Operation(summary = "分页查询餐券核销流水", description = "返回已完成的 POS 和车载终端餐券核销金额，供财务清算生成商户应结报表。")
    public Result<VoucherRedemptionPageVO> redemptions(
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return Result.success(redemptions.page(page, size));
    }

    @PostMapping("/approvals/{approvalId}/decisions")
    @Operation(summary = "处理餐券审批", description = "批准后启用方案，退回后暂停方案。相同目标状态的重试不会重复改变结果。")
    public Result<Void> decide(@PathVariable @Size(max = 64) String approvalId,
            @Valid @RequestBody DecideVoucherApprovalDTO request, JwtAuthenticationToken authentication) {
        vouchers.decide(approvalId, request, actor(authentication));
        return Result.success(null);
    }

    private static String actor(JwtAuthenticationToken authentication) {
        String username = authentication.getToken().getClaimAsString("preferred_username");
        return username == null || username.isBlank() ? authentication.getToken().getSubject() : username;
    }
}
