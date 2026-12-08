package com.onecard.transaction.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.ReservationDecision;
import com.onecard.account.api.dto.ReservationStatus;
import com.onecard.account.api.dto.ReservationVO;
import com.onecard.account.api.dto.ReleaseReservationDTO;
import com.onecard.account.api.dto.SettleReservationDTO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.risk.api.dto.EvaluateRiskDTO;
import com.onecard.risk.api.dto.RiskDecision;
import com.onecard.risk.api.dto.RiskDecisionVO;
import com.onecard.risk.api.dto.RiskTransactionMode;
import com.onecard.transaction.dto.OfflineAcceptedDTO;
import com.onecard.transaction.dto.OfflineReviewResultDTO;
import com.onecard.transaction.entity.OfflineTransaction;
import com.onecard.transaction.entity.TransactionDebit;
import com.onecard.transaction.mapper.OfflineTransactionMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;
import org.springframework.transaction.annotation.Transactional;

@Service
@Validated
public class OfflineReviewService {
    private final OfflineTransactionMapper mapper;
    private final AccountServiceClient account;
    private final TransactionRiskGate risk;
    private final TransactionDebitService online;

    public OfflineReviewService(OfflineTransactionMapper mapper, AccountServiceClient account, TransactionRiskGate risk,
            TransactionDebitService online) {
        this.mapper = mapper;
        this.account = account;
        this.risk = risk;
        this.online = online;
    }

    public OfflineTransaction register(@Valid OfflineAcceptedDTO request) {
        return register(request, OfflineTransaction.State.HOLD_PENDING);
    }

    public OfflineTransaction registerOnlineReconciliation(@Valid OfflineAcceptedDTO request) {
        return register(request, OfflineTransaction.State.ONLINE_PENDING);
    }

    private OfflineTransaction register(OfflineAcceptedDTO request, OfflineTransaction.State state) {
        try {
            mapper.insert(request, state);
        } catch (DuplicateKeyException duplicate) {
            OfflineTransaction existing = mapper.find(request.operationId());
            if (existing == null || !matches(existing, request)) {
                throw new BizException("IDEMPOTENCY_CONFLICT", "Offline operation or source conflict");
            }
        }
        return require(request.operationId());
    }

    public OfflineTransaction find(String operationId) {
        return mapper.find(operationId);
    }

    public void validateReservationAuthorization(@Valid OfflineAcceptedDTO request) {
        Result<ReservationVO> result = account.getReservation(request.reservationId());
        if (!success(result) || !matchesReservation(request, result.data())
                || result.data().expiresAt() == null
                || !result.data().expiresAt().isAfter(java.time.Instant.now())
                || (result.data().status() != ReservationStatus.ACTIVE
                        && result.data().status() != ReservationStatus.PARTIALLY_CLOSED)) {
            throw new BizException("OFFLINE_RESERVATION_UNAVAILABLE",
                    "Offline reservation is not available for this device debit");
        }
    }

    public OfflineTransaction advance(String operationId) {
        OfflineTransaction current = require(operationId);
        if (current.state() == OfflineTransaction.State.HOLD_PENDING) hold(current);
        else if (current.state() == OfflineTransaction.State.RISK_PENDING) evaluate(current);
        else if (current.state() == OfflineTransaction.State.ONLINE_PENDING) reconcileOnline(current);
        return require(operationId);
    }

    public List<OfflineTransaction> pendingAfter(String operationId, int limit) {
        if (operationId == null || limit < 1 || limit > 1000) {
            throw new BizException("VALIDATION_ERROR", "Invalid offline recovery cursor or batch size");
        }
        return mapper.pendingAfter(operationId, limit);
    }

    @Transactional
    public OfflineTransaction applyReviewResult(@Valid @NotNull OfflineReviewResultDTO event) {
        if ((event.decision() != OfflineReviewResultDTO.Decision.COMPENSATING) != (event.journalId() != null)) {
            throw new BizException("VALIDATION_ERROR", "Review result journal does not match decision");
        }
        OfflineTransaction current = mapper.find(event.offlineOperationId(), true);
        if (current == null) throw new BizException("NOT_FOUND", "Offline operation was not found");
        if (!current.reservationId().equals(event.reservationId()) || current.amount().compareTo(event.amount()) != 0) {
            throw new BizException("IDEMPOTENCY_CONFLICT", "Review result content conflict");
        }
        boolean compensation = event.decision() == OfflineReviewResultDTO.Decision.COMPENSATED;
        if (mapper.findReviewResult(event.eventId(), !compensation) != null) {
            throw new BizException("IDEMPOTENCY_CONFLICT", "Review event type conflict");
        }
        OfflineReviewResultDTO existing = mapper.findReviewResult(event.eventId(), compensation);
        if (existing != null) {
            if (!sameReviewResult(existing, event)) throw new BizException("IDEMPOTENCY_CONFLICT", "Review event content conflict");
            return current;
        }
        if (current.state() != (compensation ? OfflineTransaction.State.COMPENSATING : OfflineTransaction.State.NEED_REVIEW)) {
            throw new BizException("REVIEW_NOT_READY", "Offline operation is not ready for review result");
        }
        mapper.insertReviewResult(event);
        mapper.transition(current.operationId(), current.state(), compensation ? OfflineTransaction.State.COMPENSATED
                : event.decision() == OfflineReviewResultDTO.Decision.APPROVED
                ? OfflineTransaction.State.POSTED : OfflineTransaction.State.COMPENSATING, current.riskReason());
        return require(current.operationId());
    }

    private static boolean sameReviewResult(OfflineReviewResultDTO first, OfflineReviewResultDTO second) {
        return first.eventId().equals(second.eventId()) && first.reviewOperationId().equals(second.reviewOperationId())
                && first.offlineOperationId().equals(second.offlineOperationId()) && first.reservationId().equals(second.reservationId())
                && first.amount().compareTo(second.amount()) == 0 && first.decision() == second.decision()
                && Objects.equals(first.journalId(), second.journalId());
    }

    private void hold(OfflineTransaction current) {
        Result<ReservationVO> result = account.getReservation(current.reservationId());
        if (!success(result) || !matchesReservation(current, result.data())) return;
        var request = new SettleReservationDTO(current.operationId(), current.operationId(), ReservationDecision.NEED_REVIEW,
                current.amount().toPlainString(), "DEVICE_EVIDENCE_UNVERIFIED");
        Result<ReservationVO> held = account.settleReservation(current.reservationId(), request);
        if (success(held) && matchesReservation(current, held.data()) && held.data().status() == ReservationStatus.NEED_REVIEW) {
            mapper.transition(current.operationId(), current.state(), OfflineTransaction.State.RISK_PENDING, null);
        }
    }

    private void evaluate(OfflineTransaction current) {
        var occurredAt = current.occurredAt().truncatedTo(ChronoUnit.MICROS);
        Result<RiskDecisionVO> result = risk.evaluate(new EvaluateRiskDTO(current.operationId(), current.accountId(),
                current.cardId(), current.amount().toPlainString(), RiskTransactionMode.OFFLINE_REPLAY, occurredAt));
        if (success(result) && current.operationId().equals(result.data().operationId())
                && occurredAt.equals(result.data().transactionTime()) && result.data().decision() == RiskDecision.NEED_REVIEW
                && result.data().reason() != null && result.data().reason().length() <= 128) {
            mapper.transition(current.operationId(), current.state(), OfflineTransaction.State.NEED_REVIEW, result.data().reason());
        }
    }

    private void reconcileOnline(OfflineTransaction current) {
        TransactionDebit transaction = online.find(current.operationId());
        if (transaction == null || (transaction.state() != TransactionDebit.State.COMPLETED
                && transaction.state() != TransactionDebit.State.REJECTED)) return;

        Result<ReservationVO> result = account.getReservation(current.reservationId());
        if (!success(result) || !matchesReservationIdentity(current, result.data())) return;
        OfflineTransaction.State reconciledState = transaction.state() == TransactionDebit.State.REJECTED
                ? OfflineTransaction.State.REJECTED_RECONCILED : OfflineTransaction.State.RECONCILED;
        BigDecimal remaining;
        try {
            remaining = new BigDecimal(result.data().remainingAmount());
        } catch (NumberFormatException invalidAmount) {
            return;
        }
        if (remaining.signum() == 0) {
            mapper.transition(current.operationId(), current.state(), reconciledState, null);
            return;
        }
        if (remaining.compareTo(current.amount()) < 0
                || result.data().status() == ReservationStatus.NEED_REVIEW
                || result.data().status() == ReservationStatus.SETTLED
                || result.data().status() == ReservationStatus.RELEASED) return;

        String releaseOperationId = reconciliationOperationId(current.operationId());
        Result<ReservationVO> released = account.releaseReservation(current.reservationId(),
                new ReleaseReservationDTO(releaseOperationId, current.amount().toPlainString(),
                        "ONLINE_OPERATION_SETTLED"));
        if (success(released) && matchesReleasedReservation(current, remaining, released.data())) {
            mapper.transition(current.operationId(), current.state(), reconciledState, null);
        }
    }

    private OfflineTransaction require(String operationId) {
        OfflineTransaction current = mapper.find(operationId);
        if (current == null) throw new BizException("NOT_FOUND", "Offline operation was not found");
        return current;
    }

    private static boolean matchesReservation(OfflineTransaction current, ReservationVO reservation) {
        if (!matchesReservationIdentity(current, reservation) || reservation.remainingAmount() == null) return false;
        try {
            return new BigDecimal(reservation.remainingAmount()).compareTo(current.amount()) >= 0;
        } catch (NumberFormatException invalidAmount) {
            return false;
        }
    }

    private static boolean matchesReservation(OfflineAcceptedDTO request, ReservationVO reservation) {
        if (reservation == null || request.reservationId() == null
                || !request.reservationId().equals(reservation.reservationId())
                || !request.accountId().equals(reservation.accountId()) || !request.cardId().equals(reservation.cardId())
                || !request.terminalId().equals(reservation.deviceId()) || request.tokenVersion() != reservation.tokenVersion()
                || request.currency() != reservation.currency() || reservation.remainingAmount() == null) return false;
        try {
            return new BigDecimal(reservation.remainingAmount()).compareTo(new BigDecimal(request.amount())) >= 0;
        } catch (NumberFormatException invalidAmount) {
            return false;
        }
    }

    private static boolean matchesReservationIdentity(OfflineTransaction current, ReservationVO reservation) {
        return reservation != null && current.reservationId().equals(reservation.reservationId())
                && current.accountId().equals(reservation.accountId()) && current.cardId().equals(reservation.cardId())
                && current.terminalId().equals(reservation.deviceId()) && current.tokenVersion() == reservation.tokenVersion()
                && current.currency() == reservation.currency();
    }

    private static boolean matchesReleasedReservation(OfflineTransaction current, BigDecimal previousRemaining,
            ReservationVO reservation) {
        if (!matchesReservationIdentity(current, reservation) || reservation.remainingAmount() == null) return false;
        try {
            return new BigDecimal(reservation.remainingAmount())
                    .compareTo(previousRemaining.subtract(current.amount())) == 0;
        } catch (NumberFormatException invalidAmount) {
            return false;
        }
    }

    private static String reconciliationOperationId(String operationId) {
        return "offline-reconcile:" + java.util.UUID.nameUUIDFromBytes(
                operationId.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static boolean matches(OfflineTransaction value, OfflineAcceptedDTO request) {
        return value.tenantId().equals(request.tenantId()) && value.terminalId().equals(request.terminalId())
                && value.localSequence() == request.localSequence() && value.reservationId().equals(request.reservationId())
                && value.accountId().equals(request.accountId()) && value.cardId().equals(request.cardId())
                && value.amount().compareTo(new BigDecimal(request.amount())) == 0 && value.currency() == request.currency()
                && value.tokenVersion() == request.tokenVersion() && value.occurredAt().equals(request.occurredAt());
    }

    private static boolean success(Result<?> result) {
        return result != null && "SUCCESS".equals(result.code()) && result.data() != null;
    }
}
