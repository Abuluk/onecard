package com.onecard.transaction.service;

import com.onecard.common.exception.BizException;
import com.onecard.transaction.api.dto.TransactionCreditDTO;
import com.onecard.transaction.api.dto.TransactionCreditOutcome;
import com.onecard.transaction.api.dto.TransactionCreditOutcomeDTO;
import com.onecard.transaction.entity.TransactionCredit;
import com.onecard.transaction.entity.TransactionCredit.State;
import com.onecard.transaction.mapper.TransactionCreditMapper;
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
public class TransactionCreditService {
    private final TransactionCreditMapper mapper;
    private final Clock clock;

    @Autowired
    public TransactionCreditService(TransactionCreditMapper mapper) {
        this(mapper, Clock.systemUTC());
    }

    TransactionCreditService(TransactionCreditMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    public TransactionCredit submit(@Valid TransactionCreditDTO request) {
        try {
            mapper.insert(request, now());
        } catch (DuplicateKeyException conflict) {
            TransactionCredit existing = mapper.find(request.operationId());
            if (existing == null || !matches(existing, request)) {
                throw new BizException("IDEMPOTENCY_CONFLICT", "Transaction operation or source conflict");
            }
        }
        return require(request.operationId());
    }

    public TransactionCredit get(String operationId) {
        return require(operationId);
    }

    public TransactionCredit recordOutcome(String operationId, TransactionCreditOutcomeDTO outcome) {
        TransactionCredit current = require(operationId);
        validateOutcome(current, outcome);
        if (current.state() == State.COMPLETED || current.state() == State.REJECTED) {
            if (sameTerminalOutcome(current, outcome)) return current;
            throw new BizException("OUTCOME_CONFLICT", "Credit outcome conflicts with the terminal transaction state");
        }
        State next = switch (outcome.outcome()) {
            case POSTED -> State.COMPLETED;
            case UNKNOWN -> State.CREDIT_UNKNOWN;
            case REJECTED -> State.REJECTED;
        };
        mapper.recordOutcome(operationId, current.state(), outcome, next, now());
        return require(operationId);
    }

    private TransactionCredit require(String operationId) {
        TransactionCredit current = mapper.find(operationId);
        if (current == null) throw new BizException("NOT_FOUND", "Transaction operation was not found");
        return current;
    }

    private static boolean matches(TransactionCredit value, TransactionCreditDTO request) {
        return value.operationId().equals(request.operationId()) && value.accountId().equals(request.accountId())
                && value.amount().compareTo(new BigDecimal(request.amount())) == 0
                && value.currency().name().equals(request.currency().name())
                && Objects.equals(value.sourceType(), request.sourceType())
                && Objects.equals(value.sourceRef(), request.sourceRef());
    }

    private static void validateOutcome(TransactionCredit current, TransactionCreditOutcomeDTO outcome) {
        if (!current.accountId().equals(outcome.accountId()) || current.currency().name().equals(outcome.currency().name()) == false) {
            throw new BizException("OUTCOME_CONFLICT", "Credit outcome does not match the transaction intent");
        }
        if (outcome.outcome() == TransactionCreditOutcome.POSTED && outcome.journalId() == null) {
            throw new BizException("VALIDATION_ERROR", "Posted credit outcome requires a journal id");
        }
        if (outcome.outcome() == TransactionCreditOutcome.REJECTED
                && (outcome.reason() == null || outcome.reason().isBlank())) {
            throw new BizException("VALIDATION_ERROR", "Rejected credit outcome requires a reason");
        }
    }

    private static boolean sameTerminalOutcome(TransactionCredit current, TransactionCreditOutcomeDTO outcome) {
        return (current.state() == State.COMPLETED && outcome.outcome() == TransactionCreditOutcome.POSTED
                && current.journalId() != null && current.journalId().equals(outcome.journalId()))
                || (current.state() == State.REJECTED && outcome.outcome() == TransactionCreditOutcome.REJECTED
                && java.util.Objects.equals(current.accountReason(), outcome.reason()));
    }

    private java.time.Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
