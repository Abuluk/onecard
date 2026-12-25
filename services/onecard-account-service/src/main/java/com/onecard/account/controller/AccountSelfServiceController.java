package com.onecard.account.controller;

import com.onecard.account.service.AccountDomainService;
import com.onecard.account.service.AccountSelfService;
import com.onecard.account.dto.CreateSelfServiceRequestDTO;
import com.onecard.account.vo.AccountBalanceSummaryVO;
import com.onecard.account.vo.SelfServiceRequestVO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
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
    private final AccountSelfService selfService;

    public AccountSelfServiceController(AccountDomainService accountService, AccountSelfService selfService) {
        this.accountService = accountService;
        this.selfService = selfService;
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

    @GetMapping("/service-requests")
    @Operation(summary = "查询我的自助服务申请", description = "返回当前登录账户最近 20 条自助服务申请。")
    public Result<List<SelfServiceRequestVO>> requests(JwtAuthenticationToken authentication) {
        return Result.success(selfService.list(accountId(authentication)));
    }

    @PostMapping("/service-requests")
    @Operation(summary = "提交自助服务申请", description = "按登录身份创建自助服务申请。operationId 用于幂等重试，交易密码不会通过该接口传输。")
    public ResponseEntity<Result<SelfServiceRequestVO>> createRequest(
            @Valid @RequestBody CreateSelfServiceRequestDTO request, JwtAuthenticationToken authentication) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.success(selfService.create(accountId(authentication), request)));
    }

    private static UUID accountId(JwtAuthenticationToken authentication) {
        try {
            return UUID.fromString(authentication.getToken().getSubject());
        } catch (IllegalArgumentException exception) {
            throw new BizException("INVALID_ACCOUNT_SUBJECT", "Authenticated subject is not a valid account identifier");
        }
    }
}
