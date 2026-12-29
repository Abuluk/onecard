package com.onecard.transaction.controller;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.transaction.dto.ClaimVoucherDTO;
import com.onecard.transaction.service.VoucherWalletService;
import com.onecard.transaction.vo.VoucherCampaignPageVO;
import com.onecard.transaction.vo.VoucherClaimPageVO;
import com.onecard.transaction.vo.VoucherClaimVO;
import com.onecard.transaction.vo.VoucherRedemptionPageVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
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
@Tag(name = "个人餐券", description = "持卡人查询可领取餐券、领取活动餐券并查看已领取券包。账户身份从 Access Token sub 解析。")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/transactions/v1/me/vouchers")
@ConditionalOnProperty(name = "onecard.transaction.api.enabled", havingValue = "true")
public class VoucherSelfServiceController {
    private final VoucherWalletService vouchers;

    public VoucherSelfServiceController(VoucherWalletService vouchers) {
        this.vouchers = vouchers;
    }

    @GetMapping("/campaigns")
    @Operation(summary = "查询可领取餐券", description = "只返回当前账户满足发放范围、有效期和活动库存条件的餐券活动。")
    public Result<VoucherCampaignPageVO> claimable(
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            JwtAuthenticationToken authentication) {
        return Result.success(vouchers.claimable(accountId(authentication), page, size));
    }

    @GetMapping
    @Operation(summary = "查询我的餐券", description = "返回当前登录账户的餐券余额、剩余次数和有效期。")
    public Result<VoucherClaimPageVO> claims(
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            JwtAuthenticationToken authentication) {
        return Result.success(vouchers.claims(accountId(authentication), page, size));
    }

    @GetMapping("/redemptions")
    @Operation(summary = "查询我的餐券核销", description = "仅返回当前登录账户本人已完成的 POS/车载餐券核销及券抵扣、持卡人支付金额。")
    public Result<VoucherRedemptionPageVO> redemptions(
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            JwtAuthenticationToken authentication) {
        return Result.success(vouchers.redemptions(accountId(authentication), page, size));
    }

    @PostMapping("/campaigns/{campaignId}/claims")
    @Operation(summary = "领取餐券", description = "领取操作以 operationId 幂等，每个账户每个活动最多领取一次。满减券和储值券按余额核销，次卡券按剩余次数核销。")
    public ResponseEntity<Result<VoucherClaimVO>> claim(
            @PathVariable String campaignId,
            @Valid @RequestBody ClaimVoucherDTO request,
            JwtAuthenticationToken authentication) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.success(vouchers.claim(accountId(authentication), campaignId, request)));
    }

    private static UUID accountId(JwtAuthenticationToken authentication) {
        try {
            return UUID.fromString(authentication.getToken().getSubject());
        } catch (IllegalArgumentException exception) {
            throw new BizException("INVALID_ACCOUNT_SUBJECT", "Authenticated subject is not a valid account identifier");
        }
    }
}
