package com.onecard.account.controller;

import com.onecard.account.service.AccountDomainService;
import com.onecard.account.vo.AccountBalanceSummaryVO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "我的账户", description = "持卡人查询由登录身份绑定的账户信息。")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/account/v1/me")
public class AccountSelfServiceController {
    private final AccountDomainService accountService;

    public AccountSelfServiceController(AccountDomainService accountService) {
        this.accountService = accountService;
    }

    @GetMapping("/balance")
    @Operation(
            summary = "查询我的余额",
            description = "根据已验证 Access Token 的 sub 读取绑定账户余额。请求不接受 accountId 参数。")
    public Result<AccountBalanceSummaryVO> balance(JwtAuthenticationToken authentication) {
        UUID accountId = accountId(authentication);
        var balance = accountService.getBalance(accountId);
        return Result.success(new AccountBalanceSummaryVO(
                balance.currency(), balance.bookBalance(), balance.availableBalance(), balance.reservedBalance()));
    }

    private static UUID accountId(JwtAuthenticationToken authentication) {
        try {
            return UUID.fromString(authentication.getToken().getSubject());
        } catch (IllegalArgumentException exception) {
            throw new BizException("INVALID_ACCOUNT_SUBJECT", "Authenticated subject is not a valid account identifier");
        }
    }
}
