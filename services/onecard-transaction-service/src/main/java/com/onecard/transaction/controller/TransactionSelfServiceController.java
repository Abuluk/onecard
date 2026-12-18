package com.onecard.transaction.controller;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.transaction.dto.TransactionHistoryQuery;
import com.onecard.transaction.service.TransactionHistoryService;
import com.onecard.transaction.vo.TransactionHistoryPageVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@Tag(name = "我的消费记录", description = "持卡人分页查询登录账户已完成的消费记录。")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/transactions/v1/me/transactions")
public class TransactionSelfServiceController {
    private final TransactionHistoryService history;

    public TransactionSelfServiceController(TransactionHistoryService history) {
        this.history = history;
    }

    @GetMapping
    @Operation(
            summary = "查询我的消费记录",
            description = "账户身份从已验证 Access Token 的 sub 获取。page 从 0 开始，size 范围为 1 到 100。")
    public Result<TransactionHistoryPageVO> list(
            @ParameterObject @ModelAttribute TransactionHistoryQuery query,
            JwtAuthenticationToken authentication) {
        return Result.success(history.listCompletedForAccount(accountId(authentication), query.page(), query.size()));
    }

    private static UUID accountId(JwtAuthenticationToken authentication) {
        try {
            return UUID.fromString(authentication.getToken().getSubject());
        } catch (IllegalArgumentException exception) {
            throw new BizException("INVALID_ACCOUNT_SUBJECT", "Authenticated subject is not a valid account identifier");
        }
    }
}
