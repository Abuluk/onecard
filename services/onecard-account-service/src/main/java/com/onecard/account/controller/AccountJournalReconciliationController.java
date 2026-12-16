package com.onecard.account.controller;

import com.onecard.account.api.dto.AccountJournalSnapshotPageVO;
import com.onecard.account.api.dto.AccountJournalSnapshotQuery;
import com.onecard.account.service.AccountLedgerReconciliationService;
import com.onecard.common.result.Result;
import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/account/internal/v1/reconciliation")
@Validated
public class AccountJournalReconciliationController {

    private final AccountLedgerReconciliationService reconciliationService;

    public AccountJournalReconciliationController(AccountLedgerReconciliationService reconciliationService) {
        this.reconciliationService = reconciliationService;
    }

    @GetMapping("/journals")
    @Operation(summary = "查询账户账本快照",
            description = "按账本记账时间范围读取只读快照。需要 onecard.account.reconciliation.read scope 和允许的服务调用身份。")
    @SecurityRequirement(name = "serviceBearer")
    public Result<AccountJournalSnapshotPageVO> findJournalSnapshots(
            @Valid @ParameterObject @ModelAttribute AccountJournalSnapshotQuery query) {
        return Result.success(reconciliationService.findJournalSnapshots(query));
    }
}
