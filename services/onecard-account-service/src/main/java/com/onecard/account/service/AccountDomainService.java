package com.onecard.account.service;

import com.onecard.account.api.dto.AccountBalanceVO;
import com.onecard.account.api.dto.AccountOperationType;
import com.onecard.account.api.dto.AccountOperationVO;
import com.onecard.account.api.dto.AccountStatus;
import com.onecard.account.api.dto.AccountVO;
import com.onecard.account.api.dto.BindCardDTO;
import com.onecard.account.api.dto.CardStatus;
import com.onecard.account.api.dto.CardVO;
import com.onecard.account.api.dto.ChangeAccountStatusDTO;
import com.onecard.account.api.dto.ChangeCardStatusDTO;
import com.onecard.account.api.dto.CreateAccountDTO;
import com.onecard.account.api.dto.CreateReservationDTO;
import com.onecard.account.api.dto.CreditFundsDTO;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.DebitFundsDTO;
import com.onecard.account.api.dto.DebitCommandStatus;
import com.onecard.account.api.dto.DebitCommandVO;
import com.onecard.account.api.dto.OperationStatus;
import com.onecard.account.api.dto.RegisterCardDTO;
import com.onecard.account.api.dto.ReleaseReservationDTO;
import com.onecard.account.api.dto.ReservationDecision;
import com.onecard.account.api.dto.ReservationStatus;
import com.onecard.account.api.dto.ReservationVO;
import com.onecard.account.api.dto.ReverseFundsDTO;
import com.onecard.account.api.dto.ReverseCreditFundsDTO;
import com.onecard.account.api.dto.SettleReservationDTO;
import com.onecard.account.mapper.AccountQueryMapper;
import com.onecard.account.mapper.AccountLedgerMapper;
import com.onecard.account.mapper.AccountOperationMapper;
import com.onecard.account.mapper.AccountOperationMapper.ExistingOperation;
import com.onecard.account.mapper.AccountDataMapper;
import com.onecard.account.mapper.AccountReviewHoldMapper;
import com.onecard.account.dto.ReviewHoldDTO;
import com.onecard.account.dto.CompensateHoldDTO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import com.onecard.account.mapper.AccountDataMapper.LockedBalance;
import com.onecard.account.mapper.AccountDataMapper.ReservationRecord;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.validation.annotation.Validated;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
@Validated
public class AccountDomainService {

    private static final String TOP_UP_CLEARING = "10000000-0000-4000-8000-000000000001";
    private static final String MERCHANT_SETTLEMENT = "10000000-0000-4000-8000-000000000002";
    private static final String REFUND_SUSPENSE = "10000000-0000-4000-8000-000000000003";
    private final AccountQueryMapper accountQueryMapper;
    private final AccountOperationMapper operationMapper;
    private final AccountLedgerMapper ledgerMapper;
    private final AccountDataMapper dataMapper;
    private final AccountReviewHoldMapper reviewHoldMapper;
    private final TransactionTemplate transaction;
    private final ObjectMapper objectMapper;

    public AccountDomainService(
            JdbcTemplate jdbc, AccountReviewHoldMapper reviewHoldMapper,
            PlatformTransactionManager transactionManager, ObjectMapper objectMapper) {
        this.accountQueryMapper = new AccountQueryMapper(jdbc);
        this.operationMapper = new AccountOperationMapper(jdbc);
        this.ledgerMapper = new AccountLedgerMapper(jdbc);
        this.dataMapper = new AccountDataMapper(jdbc);
        this.reviewHoldMapper = reviewHoldMapper;
        this.transaction = new TransactionTemplate(transactionManager);
        this.objectMapper = objectMapper;
    }

    public AccountVO createAccount(CreateAccountDTO request, String actor) {
        return idempotent(request.operationId(), "CREATE_ACCOUNT", List.of(actor, request), null,
                AccountVO.class, operationId -> {
            UUID accountId = UUID.randomUUID();
            dataMapper.createAccount(accountId, request);
            createCustomerLedgerAccounts(accountId);
            AccountVO result = new AccountVO(accountId, request.subjectSource(), request.subjectRef(),
                    AccountStatus.ACTIVE, CurrencyCode.CNY);
            audit(operationId, actor, "ACCOUNT_CREATED", "ACCOUNT", accountId, null, "SUCCESS");
            enqueue(operationId, "ACCOUNT_CREATED", "ACCOUNT", accountId.toString(),
                    new AccountStateEvent(accountId, AccountStatus.ACTIVE));
            return new IdempotentResult<>(result, accountId, null, null);
        }).value();
    }

    public AccountVO createAccount(UUID accountId, CreateAccountDTO request, String actor) {
        return idempotent(request.operationId(), "CREATE_ACCOUNT", List.of(actor, accountId, request), null,
                AccountVO.class, operationId -> {
                    dataMapper.createAccount(accountId, request);
                    createCustomerLedgerAccounts(accountId);
                    AccountVO result = new AccountVO(accountId, request.subjectSource(), request.subjectRef(),
                            AccountStatus.ACTIVE, CurrencyCode.CNY);
                    audit(operationId, actor, "ACCOUNT_CREATED", "ACCOUNT", accountId, null, "SUCCESS");
                    enqueue(operationId, "ACCOUNT_CREATED", "ACCOUNT", accountId.toString(),
                            new AccountStateEvent(accountId, AccountStatus.ACTIVE));
                    return new IdempotentResult<>(result, accountId, null, null);
                }).value();
    }

    public AccountVO getAccount(UUID accountId) {
        return accountQueryMapper.findAccount(accountId).orElseThrow(() -> notFound("Account was not found"));
    }

    public AccountBalanceVO getBalance(UUID accountId) {
        return dataMapper.findBalance(accountId).orElseThrow(() -> notFound("Account was not found"));
    }

    public AccountVO changeAccountStatus(UUID accountId, ChangeAccountStatusDTO request, String actor) {
        return idempotent(request.operationId(), "CHANGE_ACCOUNT_STATUS", List.of(actor, accountId, request), accountId.toString(),
                AccountVO.class, operationId -> {
            AccountStatus current = lockAccount(accountId);
            requireAllowed(accountStatusTransition(current, request.targetStatus()), "Account status transition is invalid");
            if (request.targetStatus() == AccountStatus.CLOSED) ensureClosable(accountId, operationId);
            dataMapper.updateAccountStatus(accountId, request.targetStatus());
            AccountVO result = getAccount(accountId);
            audit(operationId, actor, "ACCOUNT_STATUS_CHANGED", "ACCOUNT", accountId, request.reason(), "SUCCESS");
            enqueue(operationId, "ACCOUNT_STATUS_CHANGED", "ACCOUNT", accountId.toString(),
                    new AccountStateEvent(accountId, request.targetStatus()));
            return new IdempotentResult<>(result, accountId, null, null);
        }).value();
    }

    public CardVO registerCard(RegisterCardDTO request, String actor) {
        return idempotent(request.operationId(), "REGISTER_CARD", List.of(actor, request), null,
                CardVO.class, operationId -> {
            UUID cardId = UUID.randomUUID();
            dataMapper.createCard(cardId, request.issuer(), sha256(request.cardToken()));
            CardVO result = new CardVO(cardId, request.issuer(), CardStatus.ACTIVE, null);
            audit(operationId, actor, "CARD_REGISTERED", "CARD", cardId, null, "SUCCESS");
            enqueue(operationId, "CARD_REGISTERED", "CARD", cardId.toString(), result);
            return new IdempotentResult<>(result, null, null, null);
        }).value();
    }

    public CardVO changeCardStatus(UUID cardId, ChangeCardStatusDTO request, String actor) {
        return idempotent(request.operationId(), "CHANGE_CARD_STATUS", List.of(actor, cardId, request), null,
                CardVO.class, operationId -> {
            CardVO current = lockCard(cardId);
            requireAllowed(cardStatusTransition(current.status(), request.targetStatus()), "Card status transition is invalid");
            dataMapper.updateCardStatus(cardId, request.targetStatus());
            CardVO result = cardById(cardId);
            audit(operationId, actor, "CARD_STATUS_CHANGED", "CARD", cardId, request.reason(), "SUCCESS");
            enqueue(operationId, "CARD_STATUS_CHANGED", "CARD", cardId.toString(), result);
            return new IdempotentResult<>(result, null, null, null);
        }).value();
    }

    public CardVO getCard(UUID cardId) {
        return cardById(cardId);
    }

    public List<CardVO> cards(UUID accountId) {
        getAccount(accountId);
        return accountQueryMapper.findCards(accountId);
    }

    public CardVO changeCardStatusForAccount(UUID accountId, UUID cardId, ChangeCardStatusDTO request, String actor) {
        requireAllowed(request.targetStatus() == CardStatus.ACTIVE || request.targetStatus() == CardStatus.LOST,
                "Cardholders may only report a card lost or restore a lost card");
        return idempotent(request.operationId(), "CHANGE_OWN_CARD_STATUS", List.of(actor, accountId, cardId, request),
                accountId.toString(), CardVO.class, operationId -> {
                    lockAccount(accountId);
                    CardVO current = lockCard(cardId);
                    requireAllowed(accountId.equals(current.accountId()), "Card is not bound to the authenticated account");
                    requireAllowed(cardStatusTransition(current.status(), request.targetStatus()),
                            "Card status transition is invalid");
                    dataMapper.updateCardStatus(cardId, request.targetStatus());
                    CardVO result = cardById(cardId);
                    audit(operationId, actor, "CARD_STATUS_CHANGED", "CARD", cardId, request.reason(), "SUCCESS");
                    enqueue(operationId, "CARD_STATUS_CHANGED", "CARD", cardId.toString(), result);
                    return new IdempotentResult<>(result, accountId, null, null);
                }).value();
    }

    public CardVO bindCard(UUID accountId, UUID cardId, BindCardDTO request, String actor) {
        return idempotent(request.operationId(), "BIND_CARD", List.of(actor, accountId, cardId, request),
                accountId.toString(), CardVO.class, operationId -> {
            AccountStatus accountStatus = lockAccount(accountId);
            requireAllowed(accountStatus == AccountStatus.ACTIVE, "Account must be active to bind a card");
            CardVO card = lockCard(cardId);
            requireAllowed(card.status() == CardStatus.ACTIVE, "Card must be active to bind an account");
            if (dataMapper.hasCardBinding(cardId)) {
                throw conflict("Card is already bound to an account");
            }
            dataMapper.bindCard(accountId, cardId);
            CardVO result = new CardVO(cardId, card.issuer(), card.status(), accountId);
            audit(operationId, actor, "CARD_BOUND", "CARD", cardId, request.reason(), "SUCCESS");
            enqueue(operationId, "CARD_BOUND", "CARD", cardId.toString(), result);
            return new IdempotentResult<>(result, accountId, null, null);
        }).value();
    }

    public void unbindCard(UUID accountId, UUID cardId, String operationId, String reason, String actor) {
        idempotent(operationId, "UNBIND_CARD", List.of(actor, accountId, cardId, reason), accountId.toString(),
                Boolean.class, id -> {
            lockAccount(accountId);
            lockCard(cardId);
            int removed = dataMapper.unbindCard(accountId, cardId);
            if (removed != 1) throw notFound("Card binding was not found");
            audit(id, actor, "CARD_UNBOUND", "CARD", cardId, reason, "SUCCESS");
            enqueue(id, "CARD_UNBOUND", "CARD", cardId.toString(), new BindingEvent(accountId, cardId));
            return new IdempotentResult<>(Boolean.TRUE, accountId, null, null);
        });
    }

    public AccountOperationVO credit(CreditFundsDTO request, String actor) {
        BigDecimal amount = AccountMoney.parsePositive(request.amount());
        return postFunds(request.operationId(), "CREDIT", request, request.accountId(), amount, request.sourceType(),
                request.sourceRef(), null, actor, () -> {
                    AccountStatus status = lockAccount(request.accountId());
                    requireAllowed(status != AccountStatus.CLOSED, "Closed accounts cannot receive ordinary credits");
                    UUID journalId = UUID.randomUUID();
                    ensureCapacity(request.accountId(), amount, true);
                    dataMapper.creditBalance(request.accountId(), amount);
                    AccountOperationVO result = operationResult(request.operationId(), request.accountId(),
                            AccountOperationType.CREDIT, amount, journalId);
                    postJournal(journalId, request.operationId(), request.accountId(), "CREDIT", null, amount,
                            TOP_UP_CLEARING, customerLedger(request.accountId(), "CUSTOMER_AVAILABLE"));
                    audit(request.operationId(), actor, "FUNDS_CREDITED", "ACCOUNT", request.accountId(), null, "SUCCESS");
                    enqueue(request.operationId(), "FUNDS_CREDITED", "ACCOUNT", request.accountId().toString(), result);
                    return result;
                });
    }

    public AccountOperationVO debit(DebitFundsDTO request, String actor) {
        BigDecimal amount = AccountMoney.parsePositive(request.amount());
        return postFunds(request.operationId(), "DEBIT", request, request.accountId(), amount, request.sourceType(),
                request.sourceRef(), null, actor, () -> {
                    AccountStatus status = lockAccount(request.accountId());
                    requireAllowed(status == AccountStatus.ACTIVE, "Account must be active for a debit");
                    requireAllowed(dataMapper.activeClosureRefund(request.accountId()) == null, "Closure refund is pending");
                    CardVO card = lockCard(request.cardId());
                    requireAllowed(card.status() == CardStatus.ACTIVE, "Card must be active for a debit");
                    requireAllowed(request.accountId().equals(card.accountId()), "Card is not bound to the account");
                    UUID journalId = UUID.randomUUID();
                    LockedBalance balance = lockBalance(request.accountId());
                    BigDecimal availableDebit = balance.available().min(amount);
                    BigDecimal reservedDebit = amount.subtract(availableDebit);
                    ReservationRecord reservation = null;
                    if (reservedDebit.signum() > 0) {
                        requireAllowed(hasReservationAuthorization(request),
                                "Account has insufficient available balance");
                        reservation = dataMapper.findReservation(request.reservationId(), true);
                        requireAllowed(matchesReservationAuthorization(request, reservation),
                                "Reservation is not authorized for this debit");
                        requireAllowed(new BigDecimal(reservation.view().remainingAmount()).compareTo(reservedDebit) >= 0,
                                "Account has insufficient reserved balance");
                    }
                    dataMapper.debitBalance(request.accountId(), amount, availableDebit, reservedDebit);
                    if (reservedDebit.signum() > 0) {
                        BigDecimal remaining = new BigDecimal(reservation.view().remainingAmount()).subtract(reservedDebit);
                        ReservationStatus nextStatus = remaining.signum() == 0
                                ? (reservation.releasedAmount().signum() > 0
                                        ? ReservationStatus.PARTIALLY_CLOSED : ReservationStatus.SETTLED)
                                : (reservation.releasedAmount().signum() > 0
                                        ? ReservationStatus.PARTIALLY_CLOSED : ReservationStatus.ACTIVE);
                        dataMapper.settleReservation(request.reservationId(), reservedDebit, remaining, nextStatus);
                    }
                    AccountOperationVO result = operationResult(request.operationId(), request.accountId(),
                            AccountOperationType.DEBIT, amount, journalId);
                    ledgerMapper.postDebitJournal(journalId, request.operationId(), request.accountId(), amount,
                            availableDebit, customerLedger(request.accountId(), "CUSTOMER_AVAILABLE"), reservedDebit,
                            customerLedger(request.accountId(), "CUSTOMER_RESERVED"), MERCHANT_SETTLEMENT);
                    audit(request.operationId(), actor, "FUNDS_DEBITED", "ACCOUNT", request.accountId(), null, "SUCCESS");
                    enqueue(request.operationId(), "FUNDS_DEBITED", "ACCOUNT", request.accountId().toString(), result);
                    return result;
                });
    }

    public DebitCommandVO debitCommand(DebitFundsDTO request, String actor) {
        BigDecimal amount = AccountMoney.parsePositive(request.amount());
        return idempotent(request.operationId(), "DEBIT_COMMAND", List.of(actor, request), null,
                DebitCommandVO.class, id -> {
                    dataMapper.updateOperationForFunds(id, amount, null, request.sourceType(), request.sourceRef());
                    AccountStatus status = lockAccount(request.accountId());
                    String reason = null;
                    if (status != AccountStatus.ACTIVE) {
                        reason = "ACCOUNT_INACTIVE";
                    } else if (dataMapper.activeClosureRefund(request.accountId()) != null) {
                        reason = "ACCOUNT_CLOSURE_REFUND_PENDING";
                    } else {
                        CardVO card = lockCard(request.cardId());
                        if (card.status() != CardStatus.ACTIVE) reason = "CARD_INACTIVE";
                        else if (!request.accountId().equals(card.accountId())) reason = "CARD_NOT_BOUND";
                    }
                    LockedBalance balance = reason == null ? lockBalance(request.accountId()) : null;
                    ReservationRecord reservation = null;
                    BigDecimal availableDebit = balance == null ? BigDecimal.ZERO : balance.available().min(amount);
                    BigDecimal reservedDebit = amount.subtract(availableDebit);
                    if (reason == null && hasPartialReservationAuthorization(request)) {
                        reason = "RESERVATION_NOT_AUTHORIZED";
                    }
                    if (reason == null && reservedDebit.signum() > 0) {
                        if (!hasReservationAuthorization(request)) {
                            reason = "INSUFFICIENT_FUNDS";
                        } else {
                            reservation = dataMapper.findReservation(request.reservationId(), true);
                            if (!matchesReservationAuthorization(request, reservation)) {
                                reason = "RESERVATION_NOT_AUTHORIZED";
                            } else if (new BigDecimal(reservation.view().remainingAmount()).compareTo(reservedDebit) < 0) {
                                reason = "INSUFFICIENT_FUNDS";
                            }
                        }
                    }
                    if (reason != null) {
                        var result = new DebitCommandVO(id, request.accountId(), amount.toPlainString(), request.currency(),
                                DebitCommandStatus.REJECTED, reason, null);
                        audit(id, actor, "FUNDS_DEBIT_REJECTED", "ACCOUNT", request.accountId(), reason, "REJECTED");
                        return new IdempotentResult<>(result, request.accountId(), amount, null, "REJECTED");
                    }
                    UUID journalId = UUID.randomUUID();
                    dataMapper.debitBalance(request.accountId(), amount, availableDebit, reservedDebit);
                    if (reservedDebit.signum() > 0) {
                        BigDecimal remaining = new BigDecimal(reservation.view().remainingAmount()).subtract(reservedDebit);
                        ReservationStatus nextStatus = remaining.signum() == 0
                                ? (reservation.releasedAmount().signum() > 0
                                        ? ReservationStatus.PARTIALLY_CLOSED : ReservationStatus.SETTLED)
                                : (reservation.releasedAmount().signum() > 0
                                        ? ReservationStatus.PARTIALLY_CLOSED : ReservationStatus.ACTIVE);
                        dataMapper.settleReservation(request.reservationId(), reservedDebit, remaining, nextStatus);
                    }
                    ledgerMapper.postDebitJournal(journalId, id, request.accountId(), amount, availableDebit,
                            customerLedger(request.accountId(), "CUSTOMER_AVAILABLE"), reservedDebit,
                            customerLedger(request.accountId(), "CUSTOMER_RESERVED"), MERCHANT_SETTLEMENT);
                    AccountOperationVO event = operationResult(id, request.accountId(), AccountOperationType.DEBIT, amount, journalId);
                    audit(id, actor, "FUNDS_DEBITED", "ACCOUNT", request.accountId(), null, "SUCCESS");
                    enqueue(id, "FUNDS_DEBITED", "ACCOUNT", request.accountId().toString(), event);
                    var result = new DebitCommandVO(id, request.accountId(), amount.toPlainString(), request.currency(),
                            DebitCommandStatus.POSTED, null, journalId);
                    return new IdempotentResult<>(result, request.accountId(), amount, journalId);
                }).value();
    }

    public DebitCommandVO getDebitCommand(String operationId) {
        ExistingOperation existing = operationMapper.find(operationId);
        if (existing == null || !"DEBIT_COMMAND".equals(existing.operationType())) {
            throw notFound("Debit command was not found");
        }
        return readResult(existing.resultPayload(), DebitCommandVO.class).value();
    }

    public AccountOperationVO reverse(ReverseFundsDTO request, String actor) {
        String operationActor = request.operatorId() == null || request.operatorId().isBlank()
                ? actor : "user:" + request.operatorId();
        BigDecimal amount = AccountMoney.parsePositive(request.amount());
        return postFunds(request.operationId(), "REVERSAL", request, request.accountId(), amount, request.sourceType(),
                request.sourceRef(), request.originalOperationId(), operationActor, () -> {
                    AccountStatus status = lockAccount(request.accountId());
                    AccountOperationVO original = dataMapper.findOperation(request.originalOperationId(), false, true);
                    if (original == null) throw notFound("Original operation was not found");
                    requireAllowed(original.operationType() == AccountOperationType.DEBIT
                                    && original.status() == OperationStatus.POSTED
                                    && original.accountId().equals(request.accountId()),
                            "Only a posted debit for this account can be reversed");
                    BigDecimal reversed = dataMapper.reversedAmount(request.originalOperationId());
                    requireAllowed(reversed.add(amount).compareTo(new BigDecimal(original.amount())) <= 0,
                            "Cumulative reversals exceed the original debit");
                    UUID journalId = UUID.randomUUID();
                    boolean suspense = status == AccountStatus.CLOSED;
                    if (!suspense) {
                        ensureCapacity(request.accountId(), amount, true);
                        dataMapper.creditBalance(request.accountId(), amount);
                    }
                    AccountOperationVO result = operationResult(request.operationId(), request.accountId(),
                            AccountOperationType.REVERSAL, amount, journalId);
                    postJournal(journalId, request.operationId(), request.accountId(), "REVERSAL",
                            request.originalOperationId(), amount, MERCHANT_SETTLEMENT,
                            suspense ? REFUND_SUSPENSE : customerLedger(request.accountId(), "CUSTOMER_AVAILABLE"));
                    audit(request.operationId(), actor, "FUNDS_REVERSED", "ACCOUNT", request.accountId(),
                            request.reason(), "SUCCESS");
                    enqueue(request.operationId(), "FUNDS_REVERSED", "ACCOUNT", request.accountId().toString(), result);
                    return result;
                });
    }

    public AccountOperationVO reverseCredit(ReverseCreditFundsDTO request, String actor) {
        BigDecimal amount = AccountMoney.parsePositive(request.amount());
        return postFunds(request.operationId(), "CREDIT_REVERSAL", request, request.accountId(), amount,
                request.sourceType(), request.sourceRef(), request.originalOperationId(), actor, () -> {
                    AccountStatus status = lockAccount(request.accountId());
                    var hold = dataMapper.activeClosureRefund(request.accountId());
                    boolean closureRefund = "ACCOUNT_CLOSURE_REFUND".equals(request.sourceType());
                    if (closureRefund) {
                        requireAllowed(hold != null && hold.operationId().equals(request.operationId())
                                && hold.originalOperationId().equals(request.originalOperationId())
                                && hold.amount().compareTo(amount) == 0 && status != AccountStatus.CLOSED,
                                "Matching closure refund hold is required");
                    } else {
                        requireAllowed(status == AccountStatus.ACTIVE && hold == null,
                                "Account must be active and have no pending closure refund for a credit reversal");
                    }
                    AccountOperationVO original = dataMapper.findOperation(request.originalOperationId(), false, true);
                    if (original == null) throw notFound("Original credit operation was not found");
                    requireAllowed(original.operationType() == AccountOperationType.CREDIT
                                    && original.status() == OperationStatus.POSTED
                                    && original.accountId().equals(request.accountId()),
                            "Only a posted credit for this account can be reversed");
                    BigDecimal reversed = dataMapper.reversedAmount(request.originalOperationId());
                    requireAllowed(reversed.add(amount).compareTo(new BigDecimal(original.amount())) <= 0,
                            "Cumulative credit reversals exceed the original credit");
                    AccountDataMapper.LockedBalance balance = lockBalance(request.accountId());
                    requireAllowed(balance.available().compareTo(amount) >= 0,
                            "Account has insufficient available balance for the credit reversal");
                    UUID journalId = UUID.randomUUID();
                    dataMapper.debitBalance(request.accountId(), amount);
                    AccountOperationVO result = operationResult(request.operationId(), request.accountId(),
                            AccountOperationType.CREDIT_REVERSAL, amount, journalId);
                    postJournal(journalId, request.operationId(), request.accountId(), "CREDIT_REVERSAL",
                            request.originalOperationId(), amount,
                            customerLedger(request.accountId(), "CUSTOMER_AVAILABLE"), TOP_UP_CLEARING);
                    audit(request.operationId(), actor, "FUNDS_CREDIT_REVERSED", "ACCOUNT", request.accountId(),
                            request.reason(), "SUCCESS");
                    enqueue(request.operationId(), "FUNDS_CREDIT_REVERSED", "ACCOUNT", request.accountId().toString(), result);
                    if (closureRefund) dataMapper.finishClosureRefund(request.accountId(), request.operationId(), "COMPLETED");
                    return result;
                });
    }

    public AccountOperationVO getOperation(String operationId) {
        AccountOperationVO operation = dataMapper.findOperation(operationId, true, false);
        if (operation == null) throw notFound("Account operation was not found");
        return operation;
    }

    public ReservationVO createReservation(CreateReservationDTO request, String actor) {
        BigDecimal amount = AccountMoney.parsePositive(request.amount());
        requireAllowed(request.expiresAt() == null || request.expiresAt().isAfter(Instant.now()),
                "Reservation expiry must be in the future");
        return idempotent(request.operationId(), "RESERVATION", List.of(actor, request), request.accountId().toString(),
                ReservationVO.class, operationId -> {
            AccountStatus accountStatus = lockAccount(request.accountId());
            requireAllowed(accountStatus == AccountStatus.ACTIVE, "Account must be active for a new reservation");
            requireAllowed(dataMapper.activeClosureRefund(request.accountId()) == null, "Closure refund is pending");
            CardVO card = lockCard(request.cardId());
            requireAllowed(card.status() == CardStatus.ACTIVE, "Card must be active for a new reservation");
            requireAllowed(request.accountId().equals(card.accountId()), "Card is not bound to the reservation account");
            BigDecimal available = lockBalance(request.accountId()).available();
            requireAllowed(available.compareTo(amount) >= 0, "Account has insufficient available balance");
            UUID reservationId = UUID.randomUUID();
            dataMapper.reserveBalance(request.accountId(), amount);
            dataMapper.createReservation(reservationId, operationId, request.accountId(), request.cardId(),
                    request.deviceId(), amount, request.tokenVersion(),
                    request.expiresAt() == null ? null : Timestamp.from(request.expiresAt()));
            dataMapper.updateOperationAmount(operationId, amount);
            UUID journalId = UUID.randomUUID();
            postJournal(journalId, operationId, request.accountId(), "RESERVATION", null, amount,
                    customerLedger(request.accountId(), "CUSTOMER_AVAILABLE"),
                    customerLedger(request.accountId(), "CUSTOMER_RESERVED"));
            ReservationVO result = reservationById(reservationId);
            audit(operationId, actor, "RESERVATION_CREATED", "RESERVATION", reservationId, null, "SUCCESS");
            enqueue(operationId, "RESERVATION_CREATED", "RESERVATION", reservationId.toString(), result);
            return new IdempotentResult<>(result, request.accountId(), amount, journalId, "POSTED");
        }).value();
    }

    public ReservationVO settleReservation(UUID reservationId, SettleReservationDTO request, String actor) {
        BigDecimal amount = AccountMoney.parsePositive(request.amount());
        return idempotent(request.operationId(), "RESERVATION_SETTLEMENT", List.of(actor, reservationId, request), null,
                ReservationVO.class, operationId -> {
            ReservationVO snapshot = reservationById(reservationId);
            AccountStatus accountStatus = lockAccount(snapshot.accountId());
            requireAllowed(accountStatus != AccountStatus.CLOSED, "Closed accounts cannot settle reservations");
            ReservationRecord record = lockReservation(reservationId);
            ReservationVO current = record.view();
            BigDecimal remaining = new BigDecimal(current.remainingAmount());
            requireAllowed(remaining.compareTo(amount) >= 0, "Settlement exceeds the remaining reservation");
            requireAllowed(current.status() == ReservationStatus.ACTIVE
                            || current.status() == ReservationStatus.PARTIALLY_CLOSED
                            || current.status() == ReservationStatus.NEED_REVIEW,
                    "Reservation is already complete");
            if (request.decision() == ReservationDecision.NEED_REVIEW) {
                BigDecimal heldAmount = reviewHoldMapper.heldAmount(reservationId);
                requireAllowed(current.status() != ReservationStatus.NEED_REVIEW || heldAmount.signum() > 0,
                        "Existing review allocations require reconciliation before accepting more entries");
                requireAllowed(heldAmount.add(amount).compareTo(remaining) <= 0,
                        "Offline review allocations exceed the remaining reservation");
                dataMapper.updateOperationSource(operationId, amount, request.sourceRef());
                reviewHoldMapper.insert(operationId, reservationId, request.sourceRef(), amount);
                dataMapper.markReservationForReview(reservationId);
                ReservationVO result = reservationById(reservationId);
                audit(operationId, actor, "RESERVATION_REVIEW_REQUIRED", "RESERVATION", reservationId,
                        request.reason(), "NEED_REVIEW");
                enqueue(operationId, "RESERVATION_REVIEW_REQUIRED", "RESERVATION", reservationId.toString(), result);
                return new IdempotentResult<>(result, current.accountId(), amount, null, "NEED_REVIEW");
            }
            requireAllowed(current.status() != ReservationStatus.NEED_REVIEW,
                    "Reservation requires an independent review before settlement");
            requireAllowed(current.status() == ReservationStatus.ACTIVE
                            || current.status() == ReservationStatus.PARTIALLY_CLOSED
                            || current.status() == ReservationStatus.NEED_REVIEW,
                    "Reservation is not available for settlement");
            BigDecimal newRemaining = remaining.subtract(amount);
            BigDecimal released = record.releasedAmount();
            ReservationStatus nextStatus = newRemaining.signum() == 0
                    ? (released.signum() > 0 ? ReservationStatus.PARTIALLY_CLOSED : ReservationStatus.SETTLED)
                    : (released.signum() > 0 ? ReservationStatus.PARTIALLY_CLOSED : ReservationStatus.ACTIVE);
            lockBalance(current.accountId());
            dataMapper.debitReservedBalance(current.accountId(), amount);
            dataMapper.settleReservation(reservationId, amount, newRemaining, nextStatus);
            dataMapper.updateOperationSource(operationId, amount, request.sourceRef());
            UUID journalId = UUID.randomUUID();
            postJournal(journalId, operationId, current.accountId(), "RESERVATION_SETTLEMENT", null, amount,
                    customerLedger(current.accountId(), "CUSTOMER_RESERVED"), MERCHANT_SETTLEMENT);
            ReservationVO result = reservationById(reservationId);
            audit(operationId, actor, "RESERVATION_SETTLED", "RESERVATION", reservationId,
                    request.reason(), "SUCCESS");
            enqueue(operationId, "RESERVATION_SETTLED", "RESERVATION", reservationId.toString(), result);
            return new IdempotentResult<>(result, current.accountId(), amount, journalId, "POSTED");
        }).value();
    }

    public ReservationVO reviewHold(@Valid @NotNull ReviewHoldDTO request, @NotBlank String actor) {
        return idempotent(request.operationId(), "RESERVATION_SETTLEMENT", List.of(actor, request), null,
                ReservationVO.class, operationId -> {
            var snapshot = reviewHoldMapper.find(request.holdOperationId(), false);
            if (snapshot == null) throw notFound("Review allocation was not found");
            ReservationVO reservation = reservationById(snapshot.reservationId());
            AccountStatus accountStatus = lockAccount(reservation.accountId());
            requireAllowed(accountStatus != AccountStatus.CLOSED, "Closed accounts cannot settle reservations");
            ReservationRecord record = lockReservation(snapshot.reservationId());
            var hold = reviewHoldMapper.find(request.holdOperationId(), true);
            requireAllowed(hold != null && "PENDING".equals(hold.status()), "Review allocation is already resolved");
            requireAllowed(record.view().status() == ReservationStatus.NEED_REVIEW, "Reservation is not awaiting review");
            String decision = request.decision() == ReviewHoldDTO.Decision.APPROVE ? "APPROVED" : "COMPENSATING";
            requireAllowed(reviewHoldMapper.resolve(request.holdOperationId(), operationId, decision) == 1,
                    "Review allocation is already resolved");
            if (request.decision() == ReviewHoldDTO.Decision.REJECT) {
                ReservationVO result = reservationById(snapshot.reservationId());
                audit(operationId, actor, "RESERVATION_REVIEW_REJECTED", "RESERVATION", snapshot.reservationId(),
                        request.reason(), "COMPENSATING");
                enqueue(operationId, "RESERVATION_REVIEW_REJECTED", "RESERVATION", snapshot.reservationId().toString(),
                        new ReviewHoldEvent(request.holdOperationId(), snapshot.reservationId(), hold.amount(), decision, null));
                return new IdempotentResult<>(result, reservation.accountId(), hold.amount(), null, "NEED_REVIEW");
            }
            BigDecimal remaining = new BigDecimal(record.view().remainingAmount()).subtract(hold.amount());
            requireAllowed(remaining.signum() >= 0, "Review allocation exceeds remaining reservation");
            BigDecimal unresolved = reviewHoldMapper.heldAmount(snapshot.reservationId());
            ReservationStatus next = unresolved.signum() > 0 ? ReservationStatus.NEED_REVIEW
                    : remaining.signum() == 0
                            ? (record.releasedAmount().signum() > 0 ? ReservationStatus.PARTIALLY_CLOSED : ReservationStatus.SETTLED)
                            : (record.releasedAmount().signum() > 0 ? ReservationStatus.PARTIALLY_CLOSED : ReservationStatus.ACTIVE);
            lockBalance(reservation.accountId());
            dataMapper.debitReservedBalance(reservation.accountId(), hold.amount());
            dataMapper.settleReservation(snapshot.reservationId(), hold.amount(), remaining, next);
            UUID journalId = UUID.randomUUID();
            postJournal(journalId, operationId, reservation.accountId(), "RESERVATION_SETTLEMENT", null, hold.amount(),
                    customerLedger(reservation.accountId(), "CUSTOMER_RESERVED"), MERCHANT_SETTLEMENT);
            ReservationVO result = reservationById(snapshot.reservationId());
            audit(operationId, actor, "RESERVATION_REVIEW_APPROVED", "RESERVATION", snapshot.reservationId(),
                    request.reason(), "POSTED");
            enqueue(operationId, "RESERVATION_REVIEW_APPROVED", "RESERVATION", snapshot.reservationId().toString(),
                    new ReviewHoldEvent(request.holdOperationId(), snapshot.reservationId(), hold.amount(), decision, journalId));
            return new IdempotentResult<>(result, reservation.accountId(), hold.amount(), journalId);
        }).value();
    }

    public ReservationVO compensateHold(@Valid @NotNull CompensateHoldDTO request, @NotBlank String actor) {
        return idempotent(request.operationId(), "RESERVATION_RELEASE", List.of(actor, request), null,
                ReservationVO.class, operationId -> {
            var snapshot = reviewHoldMapper.find(request.holdOperationId(), false);
            if (snapshot == null) throw notFound("Review allocation was not found");
            ReservationVO reservation = reservationById(snapshot.reservationId());
            lockAccount(reservation.accountId());
            ReservationRecord record = lockReservation(snapshot.reservationId());
            var hold = reviewHoldMapper.find(request.holdOperationId(), true);
            requireAllowed(hold != null && "COMPENSATING".equals(hold.status()), "Hold is not awaiting compensation");
            requireAllowed(record.view().status() == ReservationStatus.NEED_REVIEW, "Reservation is not awaiting review");
            BigDecimal remaining = new BigDecimal(record.view().remainingAmount()).subtract(hold.amount());
            requireAllowed(remaining.signum() >= 0, "Compensation exceeds remaining reservation");
            requireAllowed(reviewHoldMapper.compensate(request.holdOperationId(), operationId,
                    request.evidenceRef(), request.evidenceSha256()) == 1, "Hold is already compensated");
            BigDecimal unresolved = reviewHoldMapper.heldAmount(snapshot.reservationId());
            ReservationStatus next = unresolved.signum() > 0 ? ReservationStatus.NEED_REVIEW
                    : remaining.signum() == 0
                            ? (record.settledAmount().signum() > 0 ? ReservationStatus.PARTIALLY_CLOSED : ReservationStatus.RELEASED)
                            : ReservationStatus.PARTIALLY_CLOSED;
            lockBalance(reservation.accountId());
            dataMapper.releaseBalance(reservation.accountId(), hold.amount());
            dataMapper.releaseReservation(snapshot.reservationId(), hold.amount(), remaining, next);
            UUID journalId = UUID.randomUUID();
            postJournal(journalId, operationId, reservation.accountId(), "RESERVATION_RELEASE", request.holdOperationId(),
                    hold.amount(), customerLedger(reservation.accountId(), "CUSTOMER_RESERVED"),
                    customerLedger(reservation.accountId(), "CUSTOMER_AVAILABLE"));
            audit(operationId, actor, "RESERVATION_REVIEW_COMPENSATED", "RESERVATION", snapshot.reservationId(),
                    request.reason(), "COMPENSATED");
            enqueue(operationId, "RESERVATION_REVIEW_COMPENSATED", "RESERVATION", snapshot.reservationId().toString(),
                    new ReviewHoldEvent(request.holdOperationId(), snapshot.reservationId(), hold.amount(), "COMPENSATED", journalId));
            return new IdempotentResult<>(reservationById(snapshot.reservationId()), reservation.accountId(), hold.amount(), journalId);
        }).value();
    }

    public ReservationVO releaseReservation(UUID reservationId, ReleaseReservationDTO request, String actor) {
        BigDecimal amount = AccountMoney.parsePositive(request.amount());
        return idempotent(request.operationId(), "RESERVATION_RELEASE", List.of(actor, reservationId, request), null,
                ReservationVO.class,
                operationId -> {
            ReservationVO snapshot = reservationById(reservationId);
            AccountStatus accountStatus = lockAccount(snapshot.accountId());
            requireAllowed(accountStatus != AccountStatus.CLOSED, "Closed accounts cannot release reservations");
            ReservationRecord record = lockReservation(reservationId);
            ReservationVO current = record.view();
            BigDecimal remaining = new BigDecimal(current.remainingAmount());
            requireAllowed(current.status() != ReservationStatus.NEED_REVIEW,
                    "Reservation requires an independent review before release");
            requireAllowed(remaining.compareTo(amount) >= 0, "Release exceeds the remaining reservation");
            requireAllowed(current.status() == ReservationStatus.ACTIVE
                            || current.status() == ReservationStatus.PARTIALLY_CLOSED
                            || current.status() == ReservationStatus.NEED_REVIEW,
                    "Reservation is already complete");
            BigDecimal newRemaining = remaining.subtract(amount);
            ReservationStatus nextStatus = newRemaining.signum() == 0
                    ? (record.settledAmount().signum() > 0
                            ? ReservationStatus.PARTIALLY_CLOSED : ReservationStatus.RELEASED)
                    : ReservationStatus.PARTIALLY_CLOSED;
            lockBalance(current.accountId());
            dataMapper.releaseBalance(current.accountId(), amount);
            dataMapper.releaseReservation(reservationId, amount, newRemaining, nextStatus);
            dataMapper.updateOperationAmount(operationId, amount);
            UUID journalId = UUID.randomUUID();
            postJournal(journalId, operationId, current.accountId(), "RESERVATION_RELEASE", null, amount,
                    customerLedger(current.accountId(), "CUSTOMER_RESERVED"),
                    customerLedger(current.accountId(), "CUSTOMER_AVAILABLE"));
            ReservationVO result = reservationById(reservationId);
            audit(operationId, actor, "RESERVATION_RELEASED", "RESERVATION", reservationId,
                    request.reason(), "SUCCESS");
            enqueue(operationId, "RESERVATION_RELEASED", "RESERVATION", reservationId.toString(), result);
            return new IdempotentResult<>(result, current.accountId(), amount, journalId, "POSTED");
        }).value();
    }

    public ReservationVO getReservation(UUID reservationId) {
        return reservationById(reservationId);
    }

    private AccountOperationVO postFunds(String operationId, String type, Object request, UUID accountId,
            BigDecimal amount, String sourceType, String sourceRef, String originalOperationId, String actor,
            FundsPosting posting) {
        return idempotent(operationId, type, List.of(actor, request), accountId.toString(), AccountOperationVO.class, id -> {
            dataMapper.updateOperationForFunds(id, amount, originalOperationId, sourceType, sourceRef);
            AccountOperationVO result = posting.post();
            return new IdempotentResult<>(result, accountId, amount, result.journalId());
        }).value();
    }

    private <T> IdempotentResult<T> idempotent(String operationId, String type, Object request, String accountId,
            Class<T> resultType, IdempotentWork<T> work) {
        String digest = sha256(writeJson(List.of(type, request)));
        try {
            return transaction.execute(status -> {
                ExistingOperation existing = operationMapper.find(operationId);
                if (existing != null) {
                    if (!existing.requestHash().equals(digest) || !existing.operationType().equals(type)) {
                        throw conflict("Operation identifier is already bound to different request content");
                    }
                    return readResult(existing.resultPayload(), resultType);
                }
                operationMapper.begin(operationId, type, digest, accountId);
                IdempotentResult<T> result = work.apply(operationId);
                operationMapper.complete(operationId, result.status(), writeJson(result.value()),
                        result.accountId() == null ? accountId : result.accountId().toString(),
                        result.amount(), result.journalId() == null ? null : result.journalId().toString());
                return result;
            });
        } catch (DuplicateKeyException exception) {
            ExistingOperation existing = operationMapper.find(operationId);
            if (existing != null) {
                if (!existing.requestHash().equals(digest) || !existing.operationType().equals(type)) {
                    throw conflict("Operation identifier is already bound to different request content");
                }
                return readResult(existing.resultPayload(), resultType);
            }
            throw conflict("A unique account source or state constraint was violated");
        }
    }

    private <T> IdempotentResult<T> readResult(String payload, Class<T> resultType) {
        try {
            T result = objectMapper.readValue(payload, resultType);
            return new IdempotentResult<>(result, null, null, null, "POSTED");
        } catch (Exception exception) {
            throw new IllegalStateException("Stored account operation result cannot be read", exception);
        }
    }

    private AccountStatus lockAccount(UUID accountId) {
        AccountStatus status = dataMapper.lockAccount(accountId);
        if (status == null) throw notFound("Account was not found");
        return status;
    }

    private CardVO lockCard(UUID cardId) {
        return accountQueryMapper.findCard(cardId, true).orElseThrow(() -> notFound("Card was not found"));
    }

    private CardVO cardById(UUID cardId) {
        return accountQueryMapper.findCard(cardId, false).orElseThrow(() -> notFound("Card was not found"));
    }

    private ReservationVO reservationById(UUID reservationId) {
        return reservationRecord(reservationId, false).view();
    }

    private ReservationRecord lockReservation(UUID reservationId) {
        return reservationRecord(reservationId, true);
    }

    private ReservationRecord reservationRecord(UUID reservationId, boolean lock) {
        ReservationRecord record = dataMapper.findReservation(reservationId, lock);
        if (record == null) throw notFound("Reservation was not found");
        return record;
    }

    private void ensureClosable(UUID accountId, String currentOperationId) {
        LockedBalance balance = lockBalance(accountId);
        BigDecimal book = balance.book();
        BigDecimal reserved = balance.reserved();
        int activeReservations = dataMapper.activeReservations(accountId);
        int boundCards = dataMapper.boundCards(accountId);
        int pendingOperations = dataMapper.pendingOperations(accountId, currentOperationId);
        requireAllowed(book.signum() == 0 && reserved.signum() == 0 && activeReservations == 0
                && boundCards == 0 && pendingOperations == 0, "Account does not satisfy closure conditions");
    }

    private LockedBalance lockBalance(UUID accountId) {
        LockedBalance balance = dataMapper.lockBalance(accountId);
        if (balance == null) throw notFound("Account balance was not found");
        return balance;
    }

    private void ensureCapacity(UUID accountId, BigDecimal amount, boolean includeBookBalance) {
        LockedBalance balance = lockBalance(accountId);
        BigDecimal book = balance.book();
        BigDecimal available = balance.available();
        BigDecimal max = new BigDecimal("99999999999999999.99");
        requireAllowed(available.add(amount).compareTo(max) <= 0
                        && (!includeBookBalance || book.add(amount).compareTo(max) <= 0),
                "Account balance exceeds database precision");
    }

    private void createCustomerLedgerAccounts(UUID accountId) {
        ledgerMapper.createCustomerAccounts(accountId);
    }

    private String customerLedger(UUID accountId, String type) {
        String ledger = ledgerMapper.findCustomerLedger(accountId, type);
        if (ledger == null) throw notFound("Customer ledger account was not found");
        return ledger;
    }

    private void postJournal(UUID journalId, String operationId, UUID accountId, String type,
            String originalOperationId, BigDecimal amount, String debitLedger, String creditLedger) {
        ledgerMapper.postJournal(journalId, operationId, accountId, type, originalOperationId, amount,
                debitLedger, creditLedger);
    }

    private AccountOperationVO operationResult(String operationId, UUID accountId,
            AccountOperationType type, BigDecimal amount, UUID journalId) {
        return new AccountOperationVO(operationId, accountId, type, OperationStatus.POSTED,
                AccountMoney.format(amount), CurrencyCode.CNY, journalId);
    }

    private void audit(String operationId, String actor, String action, String entityType, UUID entityId,
            String reason, String outcome) {
        ledgerMapper.audit(operationId, actor, action, entityType, entityId, reason, outcome, org.slf4j.MDC.get("traceId"));
    }

    private void enqueue(String operationId, String eventType, String aggregateType, String aggregateId, Object payload) {
        ledgerMapper.enqueue(operationId, eventType, aggregateType, aggregateId, writeJson(payload));
    }

    private static boolean hasReservationAuthorization(DebitFundsDTO request) {
        return request.reservationId() != null && request.deviceId() != null && request.tokenVersion() != null;
    }

    private static boolean hasPartialReservationAuthorization(DebitFundsDTO request) {
        boolean hasAny = request.reservationId() != null || request.deviceId() != null || request.tokenVersion() != null;
        return hasAny && !hasReservationAuthorization(request);
    }

    private static boolean matchesReservationAuthorization(DebitFundsDTO request, ReservationRecord record) {
        if (record == null) return false;
        ReservationVO reservation = record.view();
        Instant now = Instant.now();
        return reservation.reservationId().equals(request.reservationId())
                && reservation.accountId().equals(request.accountId())
                && reservation.cardId().equals(request.cardId())
                && reservation.deviceId().equals(request.deviceId())
                && reservation.tokenVersion() == request.tokenVersion()
                && reservation.currency() == request.currency()
                && (reservation.expiresAt() == null || reservation.expiresAt().isAfter(now))
                && (reservation.status() == ReservationStatus.ACTIVE
                        || reservation.status() == ReservationStatus.PARTIALLY_CLOSED)
                && new BigDecimal(reservation.remainingAmount()).signum() > 0;
    }

    private static boolean accountStatusTransition(AccountStatus current, AccountStatus target) {
        if (target == null) return false;
        if (current == target) return true;
        return switch (current) {
            case ACTIVE -> target == AccountStatus.FROZEN || target == AccountStatus.CLOSED;
            case FROZEN -> target == AccountStatus.ACTIVE || target == AccountStatus.CLOSED;
            case CLOSED -> false;
        };
    }

    private static boolean cardStatusTransition(CardStatus current, CardStatus target) {
        if (target == null) return false;
        if (current == target) return true;
        return switch (current) {
            case ACTIVE -> target == CardStatus.LOST || target == CardStatus.FROZEN || target == CardStatus.CANCELLED;
            case LOST -> target == CardStatus.ACTIVE || target == CardStatus.FROZEN || target == CardStatus.CANCELLED;
            case FROZEN -> target == CardStatus.ACTIVE || target == CardStatus.CANCELLED;
            case CANCELLED -> false;
        };
    }

    private static void requireAllowed(boolean allowed, String reason) {
        if (!allowed) throw conflict(reason);
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("Account operation result cannot be serialized", exception);
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }


    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }

    private record ReviewHoldEvent(String holdOperationId, UUID reservationId, BigDecimal amount, String decision,
            UUID journalId) { }

    private record IdempotentResult<T>(T value, UUID accountId, BigDecimal amount, UUID journalId, String status) {
        private IdempotentResult(T value, UUID accountId, BigDecimal amount, UUID journalId) {
            this(value, accountId, amount, journalId, "POSTED");
        }
    }

    private record BindingEvent(UUID accountId, UUID cardId) {
    }

    private record AccountStateEvent(UUID accountId, AccountStatus status) {
    }

    @FunctionalInterface
    private interface IdempotentWork<T> {
        IdempotentResult<T> apply(String operationId);
    }

    @FunctionalInterface
    private interface FundsPosting {
        AccountOperationVO post();
    }
}
