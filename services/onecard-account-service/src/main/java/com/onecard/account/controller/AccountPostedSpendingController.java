package com.onecard.account.controller;

import com.onecard.account.api.dto.AccountPostedSpendingQuery;
import com.onecard.account.api.dto.AccountPostedSpendingVO;
import com.onecard.account.service.AccountPostedSpendingService;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@RequestMapping("/api/account/internal/v1/accounts/{accountId}/posted-spending")
@SecurityRequirement(name = "serviceBearer")
public class AccountPostedSpendingController {
    private final AccountPostedSpendingService spending;

    public AccountPostedSpendingController(AccountPostedSpendingService spending) {
        this.spending = spending;
    }

    @GetMapping
    @Operation(summary = "查询账户各滚动窗口的已入账净消费",
            description = "仅允许具备 onecard.account.balance.read 的交易服务身份调用。窗口含起点、不含 before，扣除截止前已入账且属于原消费的冲正。")
    public Result<AccountPostedSpendingVO> totals(@PathVariable UUID accountId,
            @Valid @ParameterObject @ModelAttribute AccountPostedSpendingQuery query) {
        return Result.success(spending.totals(accountId, query));
    }
}
