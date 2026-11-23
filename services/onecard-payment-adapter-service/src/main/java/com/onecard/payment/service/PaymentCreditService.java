package com.onecard.payment.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.AccountOperationType;
import com.onecard.account.api.dto.AccountOperationVO;
import com.onecard.account.api.dto.CreditFundsDTO;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.OperationStatus;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.payment.api.dto.PaymentCreditConfirmationDTO;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.entity.PaymentCredit;
import com.onecard.payment.entity.PaymentCredit.State;
import com.onecard.payment.mapper.PaymentCreditMapper;
import com.onecard.transaction.api.TransactionServiceClient;
import com.onecard.transaction.api.dto.TransactionCreditDTO;
import com.onecard.transaction.api.dto.TransactionCreditOutcome;
import com.onecard.transaction.api.dto.TransactionCreditOutcomeDTO;
import com.onecard.transaction.api.dto.TransactionCreditVO;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
public class PaymentCreditService {
    private final PaymentCreditMapper mapper;
    private final AccountServiceClient account;
    private final TransactionServiceClient transaction;
    private final Clock clock;

    @Autowired
    public PaymentCreditService(PaymentCreditMapper mapper, AccountServiceClient account,
            TransactionServiceClient transaction) {
        this(mapper, account, transaction, Clock.systemUTC());
    }

    PaymentCreditService(PaymentCreditMapper mapper, AccountServiceClient account,
            TransactionServiceClient transaction, Clock clock) {
        this.mapper = mapper;
        this.account = account;
        this.transaction = transaction;
        this.clock = clock;
    }

    public PaymentCredit submit(@Valid PaymentCreditConfirmationDTO request) {
        try {
            mapper.insert(request, now());
        } catch (DuplicateKeyException conflict) {
            PaymentCredit existing = mapper.find(request.operationId());
            if (existing == null || !matches(existing, request)) {
                throw new BizException("IDEMPOTENCY_CONFLICT", "Payment credit operation or source conflict");
            }
        }
        return advance(request.operationId());
    }

    public PaymentCredit get(String operationId) {
        return require(operationId);
    }

    public PaymentCredit advance(String operationId) {
        PaymentCredit current = require(operationId);
        if (current.state() == State.COMPLETED) return current;
        if (current.state() == State.PENDING || current.state() == State.TRANSACTION_UNKNOWN) {
            if (!ensureTransactionIntent(current)) {
                if (current.state() == State.PENDING) {
                    mapper.transition(operationId, State.PENDING, State.TRANSACTION_UNKNOWN, null, null, now());
                }
                return require(operationId);
            }
            PaymentCredit refreshed = require(operationId);
            if (refreshed.state() == State.PENDING) {
                mapper.transition(operationId, State.PENDING, State.ACCOUNT_UNKNOWN, null, "CREDIT_PENDING", now());
            } else if (refreshed.state() == State.TRANSACTION_UNKNOWN) {
                mapper.transition(operationId, State.TRANSACTION_UNKNOWN, State.ACCOUNT_UNKNOWN, null,
                        "CREDIT_PENDING", now());
            }
            current = require(operationId);
        }
        if (current.state() == State.ACCOUNT_UNKNOWN) {
            resolveAccount(current);
            current = require(operationId);
        }
        if (current.state() == State.ACCOUNT_POSTED) {
            notifyTransaction(current);
        }
        return require(operationId);
    }

    private boolean ensureTransactionIntent(PaymentCredit current) {
        Result<TransactionCreditVO> result = transaction.submitCredit(toTransactionRequest(current));
        return success(result);
    }

    private void resolveAccount(PaymentCredit current) {
        Result<AccountOperationVO> result = account.getOperation(current.operationId());
        if (!isPostedCredit(current, result)) {
            result = account.credit(toAccountRequest(current));
        }
        if (isPostedCredit(current, result)) {
            mapper.transition(current.operationId(), State.ACCOUNT_UNKNOWN, State.ACCOUNT_POSTED,
                    result.data().journalId(), "CREDIT_POSTED", now());
            return;
        }
        Result<TransactionCreditVO> transactionResult = transaction.recordCreditOutcome(current.operationId(),
                new TransactionCreditOutcomeDTO(current.accountId(),
                        com.onecard.transaction.api.dto.TransactionCurrencyCode.valueOf(current.currency().name()),
                        TransactionCreditOutcome.UNKNOWN, null, accountOutcomeReason(result)));
        mapper.transition(current.operationId(), State.ACCOUNT_UNKNOWN, State.ACCOUNT_UNKNOWN, null,
                success(transactionResult) ? transactionResult.data().state() : null, now());
    }

    private void notifyTransaction(PaymentCredit current) {
        TransactionCreditOutcomeDTO outcome = new TransactionCreditOutcomeDTO(current.accountId(),
                com.onecard.transaction.api.dto.TransactionCurrencyCode.valueOf(current.currency().name()),
                TransactionCreditOutcome.POSTED, current.accountJournalId(), null);
        Result<TransactionCreditVO> result = transaction.recordCreditOutcome(current.operationId(), outcome);
        if (success(result) && result.data().state().equals("COMPLETED")) {
            mapper.transition(current.operationId(), State.ACCOUNT_POSTED, State.COMPLETED,
                    current.accountJournalId(), "COMPLETED", now());
        }
    }

    private static boolean isPostedCredit(PaymentCredit current, Result<AccountOperationVO> result) {
        if (!success(result)) return false;
        AccountOperationVO operation = result.data();
        return current.operationId().equals(operation.operationId())
                && current.accountId().equals(operation.accountId())
                && operation.operationType() == AccountOperationType.CREDIT
                && operation.status() == OperationStatus.POSTED
                && operation.journalId() != null
                && operation.currency().name().equals(current.currency().name())
                && sameAmount(current.amount(), operation.amount());
    }

    private static String accountOutcomeReason(Result<AccountOperationVO> result) {
        if (result == null || result.code() == null || result.code().isBlank()) return "ACCOUNT_UNAVAILABLE";
        return result.code();
    }

    private static CreditFundsDTO toAccountRequest(PaymentCredit value) {
        return new CreditFundsDTO(value.operationId(), value.accountId(), value.amount().toPlainString(),
                CurrencyCode.valueOf(value.currency().name()), value.sourceType(), value.sourceRef());
    }

    private static TransactionCreditDTO toTransactionRequest(PaymentCredit value) {
        return new TransactionCreditDTO(value.operationId(), value.accountId(), value.amount().toPlainString(),
                com.onecard.transaction.api.dto.TransactionCurrencyCode.valueOf(value.currency().name()),
                value.sourceType(), value.sourceRef());
    }

    private PaymentCredit require(String operationId) {
        PaymentCredit current = mapper.find(operationId);
        if (current == null) throw new BizException("NOT_FOUND", "Payment credit operation was not found");
        return current;
    }

    private static boolean matches(PaymentCredit value, PaymentCreditConfirmationDTO request) {
        return value.operationId().equals(request.operationId()) && value.accountId().equals(request.accountId())
                && value.amount().compareTo(new BigDecimal(request.amount())) == 0
                && value.currency() == request.currency()
                && Objects.equals(value.sourceType(), request.sourceType())
                && Objects.equals(value.sourceRef(), request.sourceRef());
    }

    private static boolean success(Result<?> result) {
        return result != null && "SUCCESS".equals(result.code()) && result.data() != null;
    }

    private static boolean sameAmount(BigDecimal expected, String actual) {
        if (actual == null) return false;
        try {
            return expected.compareTo(new BigDecimal(actual)) == 0;
        } catch (NumberFormatException invalidAmount) {
            return false;
        }
    }

    private java.time.Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
