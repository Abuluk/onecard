package com.onecard.transaction.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.AccountOperationType;
import com.onecard.account.api.dto.AccountOperationVO;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.OperationStatus;
import com.onecard.account.api.dto.ReverseFundsDTO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.transaction.dto.AdminTransactionReversalDTO;
import com.onecard.transaction.dto.TransactionAdminQuery;
import com.onecard.transaction.entity.TransactionDebit;
import com.onecard.transaction.mapper.TransactionDebitMapper;
import com.onecard.transaction.vo.AdminTransactionPageVO;
import com.onecard.transaction.vo.AdminTransactionReversalVO;
import com.onecard.transaction.vo.TransactionAdminSummaryVO;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class TransactionAdminService {
    private final TransactionDebitMapper transactions;
    private final AccountServiceClient accounts;
    private final Clock clock = Clock.systemUTC();

    public TransactionAdminService(TransactionDebitMapper transactions, AccountServiceClient accounts) {
        this.transactions = transactions;
        this.accounts = accounts;
    }

    public AdminTransactionPageVO list(TransactionAdminQuery query) {
        long offset = (long) query.page() * query.size();
        return new AdminTransactionPageVO(
                transactions.findCompletedForAdmin(query.search(), query.size(), offset), query.page(), query.size(),
                transactions.countCompletedForAdmin(query.search()));
    }

    public TransactionAdminSummaryVO summary() {
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        Instant from = today.atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant to = today.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        return transactions.completedSummary(from, to);
    }

    public AdminTransactionReversalVO reverse(String originalOperationId, AdminTransactionReversalDTO request,
            String operatorId) {
        TransactionDebit original = transactions.find(originalOperationId);
        if (original == null || original.state() != TransactionDebit.State.COMPLETED) {
            throw new BizException("TRANSACTION_NOT_REFUNDABLE", "Only a completed transaction can be reversed");
        }
        ReverseFundsDTO command = new ReverseFundsDTO(request.operationId(), original.accountId(),
                original.operationId(), request.amount(), CurrencyCode.valueOf(original.currency().name()),
                "ADMIN_PURCHASE_REFUND", original.operationId(), request.reason(), operatorId);
        Result<AccountOperationVO> result = accounts.reverse(command);
        if (result == null || !"SUCCESS".equals(result.code()) || result.data() == null) {
            throw new BizException(result == null || result.code() == null ? "ACCOUNT_SERVICE_UNAVAILABLE" : result.code(),
                    "Account service could not confirm the transaction reversal");
        }
        AccountOperationVO operation = result.data();
        if (!request.operationId().equals(operation.operationId())
                || !original.accountId().equals(operation.accountId())
                || operation.operationType() != AccountOperationType.REVERSAL
                || operation.status() != OperationStatus.POSTED
                || new BigDecimal(operation.amount()).compareTo(new BigDecimal(request.amount())) != 0
                || operation.journalId() == null) {
            throw new BizException("ACCOUNT_REVERSAL_OUTCOME_UNKNOWN",
                    "Account service returned an unconfirmed transaction reversal outcome");
        }
        return new AdminTransactionReversalVO(operation.operationId(), operation.accountId(), operation.amount(),
                operation.currency(), operation.status(), operation.journalId());
    }
}
