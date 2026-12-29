package com.onecard.transaction.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.AccountOperationType;
import com.onecard.account.api.dto.AccountOperationVO;
import com.onecard.account.api.dto.DebitFundsDTO;
import com.onecard.account.api.dto.DebitCommandStatus;
import com.onecard.account.api.dto.DebitCommandVO;
import com.onecard.account.api.dto.OperationStatus;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.risk.api.dto.ConfirmRiskDTO;
import com.onecard.risk.api.dto.EvaluateRiskDTO;
import com.onecard.risk.api.dto.RiskDecision;
import com.onecard.risk.api.dto.RiskDecisionVO;
import com.onecard.risk.api.dto.RiskOutcome;
import com.onecard.risk.api.dto.RiskTransactionMode;
import com.onecard.transaction.entity.TransactionDebit;
import com.onecard.transaction.entity.TransactionDebit.State;
import com.onecard.transaction.entity.TransactionDebit.AccountProtocol;
import com.onecard.transaction.mapper.TransactionDebitMapper;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;
import org.springframework.transaction.annotation.Transactional;

@Service
@Validated
public class TransactionDebitService {
    private final TransactionDebitMapper mapper;
    private final TransactionRiskGate risk;
    private final AccountServiceClient account;
    private final TransactionNotificationOutboxService notificationOutbox;
    private final VoucherRedemptionService voucherRedemptions;
    private final Clock clock;

    @Autowired
    public TransactionDebitService(TransactionDebitMapper mapper, TransactionRiskGate risk, AccountServiceClient account,
            TransactionNotificationOutboxService notificationOutbox, VoucherRedemptionService voucherRedemptions) {
        this(mapper, risk, account, notificationOutbox, voucherRedemptions, Clock.systemUTC());
    }

    public TransactionDebitService(TransactionDebitMapper mapper, TransactionRiskGate risk, AccountServiceClient account) {
        this(mapper, risk, account, null, null, Clock.systemUTC());
    }

    TransactionDebitService(TransactionDebitMapper mapper, TransactionRiskGate risk, AccountServiceClient account, Clock clock) {
        this(mapper, risk, account, null, null, clock);
    }

    TransactionDebitService(TransactionDebitMapper mapper, TransactionRiskGate risk, AccountServiceClient account,
            TransactionNotificationOutboxService notificationOutbox, Clock clock) {
        this(mapper, risk, account, notificationOutbox, null, clock);
    }

    TransactionDebitService(TransactionDebitMapper mapper, TransactionRiskGate risk, AccountServiceClient account,
            TransactionNotificationOutboxService notificationOutbox, VoucherRedemptionService voucherRedemptions,
            Clock clock) {
        this.mapper = mapper;
        this.risk = risk;
        this.account = account;
        this.notificationOutbox = notificationOutbox;
        this.voucherRedemptions = voucherRedemptions;
        this.clock = clock;
    }

    public TransactionDebit register(@Valid DebitFundsDTO request) {
        try {
            mapper.insert(request, clock.instant().truncatedTo(ChronoUnit.MICROS));
        } catch (DuplicateKeyException conflict) {
            TransactionDebit existing = mapper.find(request.operationId());
            if (existing == null || !matches(existing, request)) {
                throw new BizException("IDEMPOTENCY_CONFLICT", "Transaction operation or source conflict");
            }
        }
        return require(request.operationId());
    }

    @Transactional
    public TransactionDebit submit(@Valid DebitFundsDTO request) {
        register(request);
        advance(request.operationId());
        advance(request.operationId());
        return advance(request.operationId());
    }

    @Transactional
    public TransactionDebit reject(@Valid DebitFundsDTO request, String reason) {
        register(request);
        TransactionDebit current = require(request.operationId());
        if (current.state() == State.RISK_PENDING) {
            boolean moved = mapper.transition(current.operationId(), State.RISK_PENDING, State.REJECTED, null, null, reason,
                    clock.instant().truncatedTo(ChronoUnit.MICROS));
            if (moved) {
                if (notificationOutbox != null) notificationOutbox.record(current, State.REJECTED, reason);
                finishVoucher(current.operationId(), State.REJECTED);
            }
        }
        return require(request.operationId());
    }

    public TransactionDebit get(String operationId) {
        return require(operationId);
    }

    public TransactionDebit find(String operationId) {
        return mapper.find(operationId);
    }

    @Transactional
    public TransactionDebit advance(String operationId) {
        TransactionDebit current = require(operationId);
        switch (current.state()) {
            case RISK_PENDING -> evaluate(current);
            case DEBIT_PENDING -> {
                if (move(current, State.DEBIT_UNKNOWN, null)) {
                    TransactionDebit unknown = require(operationId);
                    if (unknown.state() == State.DEBIT_UNKNOWN) {
                        if (unknown.accountProtocol() == AccountProtocol.COMMAND) {
                            acceptDebitCommand(unknown, account.submitDebitCommand(request(current)));
                        } else {
                            acceptAccountResult(unknown, account.debit(request(current)));
                        }
                    }
                }
            }
            case DEBIT_UNKNOWN -> {
                if (current.accountProtocol() == AccountProtocol.COMMAND) {
                    Result<DebitCommandVO> result = account.getDebitCommand(operationId);
                    if (!success(result)) result = account.submitDebitCommand(request(current));
                    acceptDebitCommand(current, result);
                } else {
                    acceptAccountResult(current, account.getOperation(operationId));
                }
            }
            case POSTED_PENDING_CONFIRMATION -> confirm(current);
            case REJECTED_PENDING_CONFIRMATION -> confirmRejection(current);
            case COMPLETED, REJECTED, NEED_REVIEW -> { }
        }
        return require(operationId);
    }

    public List<TransactionDebit> pendingAfter(String operationId, int limit) {
        if (operationId == null || limit < 1 || limit > 1000) {
            throw new BizException("VALIDATION_ERROR", "Invalid recovery cursor or batch size");
        }
        return mapper.pendingAfter(operationId, limit);
    }

    private void evaluate(TransactionDebit current) {
        var request = new EvaluateRiskDTO(current.operationId(), current.accountId(), current.cardId(),
                current.amount().toPlainString(), RiskTransactionMode.ONLINE, current.occurredAt());
        Result<RiskDecisionVO> result = risk.evaluate(request);
        if (!success(result) || !current.operationId().equals(result.data().operationId())
                || !current.occurredAt().equals(result.data().transactionTime())) return;
        RiskDecisionVO decision = result.data();
        if (decision.decision() == RiskDecision.PASS && decision.usageReserved()) move(current, State.DEBIT_PENDING, null, decision.reason());
        else if (decision.decision() == RiskDecision.REJECT) move(current, State.REJECTED, null, decision.reason());
        else if (decision.decision() == RiskDecision.NEED_REVIEW) move(current, State.NEED_REVIEW, null, decision.reason());
    }

    private void acceptAccountResult(TransactionDebit current, Result<AccountOperationVO> result) {
        if (current.state() != State.DEBIT_UNKNOWN || !success(result)) return;
        AccountOperationVO operation = result.data();
        if (!current.operationId().equals(operation.operationId()) || !current.accountId().equals(operation.accountId())
                || operation.operationType() != AccountOperationType.DEBIT || operation.currency() != current.currency()
                || !sameAmount(current.amount(), operation.amount())) return;
        if (operation.status() == OperationStatus.POSTED && operation.journalId() != null) {
            move(current, State.POSTED_PENDING_CONFIRMATION, operation.journalId());
        } else if (operation.status() == OperationStatus.NEED_REVIEW) {
            move(current, State.NEED_REVIEW, null);
        }
    }

    private void acceptDebitCommand(TransactionDebit current, Result<DebitCommandVO> result) {
        if (current.state() != State.DEBIT_UNKNOWN || !success(result)) return;
        DebitCommandVO operation = result.data();
        if (!current.operationId().equals(operation.operationId()) || !current.accountId().equals(operation.accountId())
                || operation.currency() != current.currency() || !sameAmount(current.amount(), operation.amount())) return;
        if (operation.status() == DebitCommandStatus.POSTED && operation.journalId() != null && operation.reason() == null) {
            move(current, State.POSTED_PENDING_CONFIRMATION, operation.journalId());
        } else if (operation.status() == DebitCommandStatus.REJECTED && operation.journalId() == null
                && operation.reason() != null && !operation.reason().isBlank() && operation.reason().length() <= 128) {
            boolean moved = mapper.transition(current.operationId(), current.state(), State.REJECTED_PENDING_CONFIRMATION,
                    null, null, operation.reason(), clock.instant());
            if (moved && notificationOutbox != null) {
                notificationOutbox.record(current, State.REJECTED_PENDING_CONFIRMATION, operation.reason());
            }
        }
    }

    private void confirm(TransactionDebit current) {
        Result<RiskDecisionVO> result = risk.confirm(current.operationId(), new ConfirmRiskDTO(RiskOutcome.POSTED, null));
        if (success(result) && current.operationId().equals(result.data().operationId())
                && result.data().decision() == RiskDecision.PASS && "POSTED".equals(result.data().reason())
                && !result.data().usageReserved()) move(current, State.COMPLETED, current.journalId());
    }

    private void confirmRejection(TransactionDebit current) {
        Result<RiskDecisionVO> result = risk.confirm(current.operationId(), new ConfirmRiskDTO(RiskOutcome.FAILED, null));
        if (success(result) && current.operationId().equals(result.data().operationId())
                && result.data().decision() == RiskDecision.REJECT && "DOWNSTREAM_FAILED".equals(result.data().reason())
                && !result.data().usageReserved()) move(current, State.REJECTED, null);
    }

    private boolean move(TransactionDebit current, State next, java.util.UUID journalId) {
        return move(current, next, journalId, null);
    }

    private boolean move(TransactionDebit current, State next, java.util.UUID journalId, String riskReason) {
        boolean moved = mapper.transition(current.operationId(), current.state(), next, journalId, riskReason, null,
                clock.instant());
        if (moved && notificationOutbox != null) {
            notificationOutbox.record(current, next, riskReason);
        }
        if (moved) finishVoucher(current.operationId(), next);
        return moved;
    }

    private void finishVoucher(String operationId, State state) {
        if (voucherRedemptions == null) return;
        if (state == State.COMPLETED) voucherRedemptions.complete(operationId);
        else if (state == State.REJECTED) voucherRedemptions.release(operationId);
    }

    private TransactionDebit require(String operationId) {
        TransactionDebit current = mapper.find(operationId);
        if (current == null) throw new BizException("NOT_FOUND", "Transaction operation was not found");
        return current;
    }

    private static boolean matches(TransactionDebit value, DebitFundsDTO request) {
        return value.operationId().equals(request.operationId()) && value.accountId().equals(request.accountId())
                && value.cardId().equals(request.cardId())
                && value.amount().compareTo(new BigDecimal(request.amount())) == 0 && value.currency() == request.currency()
                && Objects.equals(value.sourceType(), request.sourceType()) && Objects.equals(value.sourceRef(), request.sourceRef())
                && Objects.equals(value.reservationId(), request.reservationId())
                && Objects.equals(value.deviceId(), request.deviceId())
                && Objects.equals(value.tokenVersion(), request.tokenVersion());
    }

    private static DebitFundsDTO request(TransactionDebit value) {
        return new DebitFundsDTO(value.operationId(), value.accountId(), value.cardId(), value.amount().toPlainString(),
                value.currency(), value.sourceType(), value.sourceRef(), value.reservationId(), value.deviceId(),
                value.tokenVersion());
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
}
