package com.onecard.account.service;

import com.onecard.account.api.dto.AccountStatus;
import com.onecard.account.api.dto.ClosureRefundLimitVO;
import com.onecard.account.api.dto.ClosureRefundPreparationVO;
import com.onecard.account.api.dto.PrepareClosureRefundDTO;
import com.onecard.account.mapper.AccountDataMapper;
import com.onecard.common.exception.BizException;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountClosureRefundService {
    private final AccountDataMapper accounts;
    private final AccountClosurePreviewService preview;

    public AccountClosureRefundService(AccountDataMapper accounts, AccountClosurePreviewService preview) {
        this.accounts = accounts;
        this.preview = preview;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ClosureRefundLimitVO limit(UUID accountId, UUID paymentId) {
        lock(accountId);
        return currentLimit(accountId, paymentId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ClosureRefundPreparationVO prepare(UUID accountId, PrepareClosureRefundDTO request) {
        AccountStatus status = lock(accountId);
        BigDecimal amount = new BigDecimal(request.amount());
        var existing = accounts.closureRefund(accountId, request.reversalOperationId());
        if (existing != null) {
            if (existing.paymentId().equals(request.paymentId())
                    && existing.originalOperationId().equals(request.originalOperationId())
                    && existing.amount().compareTo(amount) == 0 && !existing.state().equals("RELEASED")) {
                return new ClosureRefundPreparationVO(existing.failureCode() == null, existing.failureCode());
            }
            return new ClosureRefundPreparationVO(false, "IDEMPOTENCY_CONFLICT");
        }
        var limit = currentLimit(accountId, request.paymentId());
        String failure = null;
        if (status == AccountStatus.CLOSED || limit.reserved() || limit.refundInProgress()) {
            failure = "CLOSURE_REFUND_BLOCKED";
        } else if (amount.compareTo(new BigDecimal(limit.availableAmount())) > 0) {
            failure = "CLOSURE_REFUND_EXCEEDS_UNUSED";
        }
        accounts.recordClosureRefund(accountId, request.paymentId(), request.reversalOperationId(),
                request.originalOperationId(), amount, failure);
        return new ClosureRefundPreparationVO(failure == null, failure);
    }

    @Transactional
    public void release(UUID accountId, String reversalOperationId) {
        lock(accountId);
        accounts.finishClosureRefund(accountId, reversalOperationId, "RELEASED");
    }

    private ClosureRefundLimitVO currentLimit(UUID accountId, UUID paymentId) {
        var balance = accounts.lockBalance(accountId);
        var sources = preview.preview(accountId).rechargeSources();
        BigDecimal unused = sources.stream().filter(source -> source.paymentId().equals(paymentId))
                .map(source -> new BigDecimal(source.remainingAmount())).findFirst().orElse(new BigDecimal("0.00"));
        boolean reserved = balance.reserved().signum() > 0 || accounts.activeReservations(accountId) > 0;
        boolean pending = accounts.activeClosureRefund(accountId) != null;
        BigDecimal available = reserved || pending ? new BigDecimal("0.00") : unused.min(balance.available());
        return new ClosureRefundLimitVO(unused.toPlainString(), available.toPlainString(), reserved, pending);
    }

    private AccountStatus lock(UUID accountId) {
        AccountStatus status = accounts.lockAccount(accountId);
        if (status == null) throw new BizException("NOT_FOUND", "Account was not found");
        return status;
    }
}
