package com.onecard.account.controller;

import com.onecard.account.api.dto.AccountJournalSnapshotPageVO;
import com.onecard.account.api.dto.AccountJournalSnapshotQuery;
import com.onecard.account.service.AccountLedgerReconciliationService;
import com.onecard.common.result.Result;
import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(
        name = "账户账本对账查询",
        description = "供清结算或审计服务分页读取账户账本的只读快照。查询按记账时间和稳定分页游标执行，不修改账户余额或账本。")
@RequestMapping("/api/account/internal/v1/reconciliation")
@Validated
public class AccountJournalReconciliationController {

    private final AccountLedgerReconciliationService reconciliationService;

    public AccountJournalReconciliationController(AccountLedgerReconciliationService reconciliationService) {
        this.reconciliationService = reconciliationService;
    }

    @GetMapping("/journals")
    @Operation(summary = "查询账户账本快照",
            description = "用途：为对账提供账户账本分录来源。使用：按记账时间窗口提交 AccountJournalSnapshotQuery，后续页使用响应游标继续查询。该接口只读，需要 onecard.account.reconciliation.read scope 和允许的服务身份。")
    @SecurityRequirement(name = "serviceBearer")
    public Result<AccountJournalSnapshotPageVO> findJournalSnapshots(
            @Valid @ParameterObject @ModelAttribute AccountJournalSnapshotQuery query) {
        return Result.success(reconciliationService.findJournalSnapshots(query));
    }
}
