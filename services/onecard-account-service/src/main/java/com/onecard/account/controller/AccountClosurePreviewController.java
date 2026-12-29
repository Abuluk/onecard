package com.onecard.account.controller;

import com.onecard.account.service.AccountClosurePreviewService;
import com.onecard.account.vo.AccountClosurePreviewVO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/account/v1")
@Tag(name = "销户结算预览", description = "按账户账簿核算剩余充值来源与需人工核对金额。")
@SecurityRequirement(name = "bearerAuth")
public class AccountClosurePreviewController {
    private final AccountClosurePreviewService closure;

    public AccountClosurePreviewController(AccountClosurePreviewService closure) {
        this.closure = closure;
    }

    @GetMapping("/me/closure-preview")
    @Operation(summary = "预览本人账户的销户结算构成", description = "持卡人身份来自令牌。预览不冻结资金、不发起退款。")
    public Result<AccountClosurePreviewVO> mine(JwtAuthenticationToken auth) {
        return Result.success(closure.preview(subject(auth)));
    }

    @GetMapping("/admin/accounts/{accountId}/closure-preview")
    @Operation(summary = "预览指定账户的销户结算构成", description = "仅管理员可用。渠道能否原路退款须在提交时复核。")
    public Result<AccountClosurePreviewVO> detail(@PathVariable UUID accountId) {
        return Result.success(closure.preview(accountId));
    }

    private static UUID subject(JwtAuthenticationToken auth) {
        try {
            return UUID.fromString(auth.getToken().getSubject());
        } catch (IllegalArgumentException invalidSubject) {
            throw new BizException("INVALID_ACCOUNT_SUBJECT", "Authenticated subject is not a valid account identifier");
        }
    }
}
