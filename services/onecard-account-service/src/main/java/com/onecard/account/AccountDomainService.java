package com.onecard.account;

import com.onecard.account.api.AccountBalanceVO;
import com.onecard.account.api.AccountOperationType;
import com.onecard.account.api.AccountOperationVO;
import com.onecard.account.api.AccountStatus;
import com.onecard.account.api.AccountVO;
import com.onecard.account.api.BindCardDTO;
import com.onecard.account.api.CardStatus;
import com.onecard.account.api.CardVO;
import com.onecard.account.api.ChangeAccountStatusDTO;
import com.onecard.account.api.ChangeCardStatusDTO;
import com.onecard.account.api.CreateAccountDTO;
import com.onecard.account.api.CreateReservationDTO;
import com.onecard.account.api.CreditFundsDTO;
import com.onecard.account.api.CurrencyCode;
import com.onecard.account.api.DebitFundsDTO;
import com.onecard.account.api.OperationStatus;
import com.onecard.account.api.RegisterCardDTO;
import com.onecard.account.api.ReleaseReservationDTO;
import com.onecard.account.api.ReservationDecision;
import com.onecard.account.api.ReservationStatus;
import com.onecard.account.api.ReservationVO;
import com.onecard.account.api.ReverseFundsDTO;
import com.onecard.account.api.SettleReservationDTO;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
public class AccountDomainService {

    private static final String TOP_UP_CLEARING = "10000000-0000-4000-8000-000000000001";
    private static final String MERCHANT_SETTLEMENT = "10000000-0000-4000-8000-000000000002";
    private static final String REFUND_SUSPENSE = "10000000-0000-4000-8000-000000000003";
    private static final RowMapper<AccountOperationVO> OPERATION_MAPPER = AccountDomainService::operation;
    private static final RowMapper<AccountVO> ACCOUNT_MAPPER = AccountDomainService::account;
    private static final RowMapper<CardVO> CARD_MAPPER = AccountDomainService::card;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final ObjectMapper objectMapper;

    public AccountDomainService(
            JdbcTemplate jdbc, PlatformTransactionManager transactionManager, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
        this.objectMapper = objectMapper;
    }

    public AccountVO createAccount(CreateAccountDTO request, String actor) {
        return idempotent(request.operationId(), "CREATE_ACCOUNT", List.of(actor, request), null,
                AccountVO.class, operationId -> {
            UUID accountId = UUID.randomUUID();
            jdbc.update("INSERT INTO account_record (account_id, subject_source, subject_ref, currency, status) "
                            + "VALUES (?, ?, ?, 'CNY', 'ACTIVE')",
                    accountId.toString(), request.subjectSource(), request.subjectRef());
            jdbc.update("INSERT INTO account_balance (account_id) VALUES (?)", accountId.toString());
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
        return one("SELECT account_id, subject_source, subject_ref, status, currency "
                        + "FROM account_record WHERE account_id = ?",
                ACCOUNT_MAPPER, accountId.toString(), "Account was not found");
    }

    public AccountBalanceVO getBalance(UUID accountId) {
        return jdbc.query("SELECT a.account_id, a.currency, b.book_balance, b.available_balance, b.reserved_balance "
                        + "FROM account_record a JOIN account_balance b ON b.account_id = a.account_id "
                        + "WHERE a.account_id = ?",
                (rs, rowNum) -> new AccountBalanceVO(
                        UUID.fromString(rs.getString("account_id")), CurrencyCode.valueOf(rs.getString("currency")),
                        AccountMoney.format(rs.getBigDecimal("book_balance")),
                        AccountMoney.format(rs.getBigDecimal("available_balance")),
                        AccountMoney.format(rs.getBigDecimal("reserved_balance"))), accountId.toString())
                .stream().findFirst().orElseThrow(() -> notFound("Account was not found"));
    }

    public AccountVO changeAccountStatus(UUID accountId, ChangeAccountStatusDTO request, String actor) {
        return idempotent(request.operationId(), "CHANGE_ACCOUNT_STATUS", List.of(actor, accountId, request), accountId.toString(),
                AccountVO.class, operationId -> {
            AccountStatus current = lockAccount(accountId);
            requireAllowed(accountStatusTransition(current, request.targetStatus()), "Account status transition is invalid");
            if (request.targetStatus() == AccountStatus.CLOSED) ensureClosable(accountId, operationId);
            jdbc.update("UPDATE account_record SET status = ?, updated_at = CURRENT_TIMESTAMP(6) WHERE account_id = ?",
                    request.targetStatus().name(), accountId.toString());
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
            jdbc.update("INSERT INTO card_record (card_id, issuer, token_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
                    cardId.toString(), request.issuer(), sha256(request.cardToken()));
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
            jdbc.update("UPDATE card_record SET status = ?, updated_at = CURRENT_TIMESTAMP(6) WHERE card_id = ?",
                    request.targetStatus().name(), cardId.toString());
            CardVO result = cardById(cardId);
            audit(operationId, actor, "CARD_STATUS_CHANGED", "CARD", cardId, request.reason(), "SUCCESS");
            enqueue(operationId, "CARD_STATUS_CHANGED", "CARD", cardId.toString(), result);
            return new IdempotentResult<>(result, null, null, null);
        }).value();
    }

    public CardVO getCard(UUID cardId) {
        return cardById(cardId);
    }

    public CardVO bindCard(UUID accountId, UUID cardId, BindCardDTO request, String actor) {
        return idempotent(request.operationId(), "BIND_CARD", List.of(actor, accountId, cardId, request),
                accountId.toString(), CardVO.class, operationId -> {
            AccountStatus accountStatus = lockAccount(accountId);
            requireAllowed(accountStatus == AccountStatus.ACTIVE, "Account must be active to bind a card");
            CardVO card = lockCard(cardId);
            requireAllowed(card.status() == CardStatus.ACTIVE, "Card must be active to bind an account");
            if (jdbc.queryForList("SELECT card_id FROM account_card WHERE card_id = ?", cardId.toString()).size() > 0) {
                throw conflict("Card is already bound to an account");
            }
            jdbc.update("INSERT INTO account_card (card_id, account_id) VALUES (?, ?)",
                    cardId.toString(), accountId.toString());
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
            int removed = jdbc.update("DELETE FROM account_card WHERE account_id = ? AND card_id = ?",
                    accountId.toString(), cardId.toString());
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
                    jdbc.update("UPDATE account_balance SET book_balance = book_balance + ?, "
                                    + "available_balance = available_balance + ?, updated_at = CURRENT_TIMESTAMP(6) "
                                    + "WHERE account_id = ?", amount, amount, request.accountId().toString());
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
                    CardVO card = lockCard(request.cardId());
                    requireAllowed(card.status() == CardStatus.ACTIVE, "Card must be active for a debit");
                    requireAllowed(jdbc.queryForList("SELECT card_id FROM account_card WHERE account_id = ? AND card_id = ?",
                            request.accountId().toString(), request.cardId().toString()).size() == 1,
                            "Card is not bound to the account");
                    UUID journalId = UUID.randomUUID();
                    lockBalance(request.accountId());
                    BigDecimal available = balance(request.accountId(), "available_balance");
                    requireAllowed(available.compareTo(amount) >= 0, "Account has insufficient available balance");
                    jdbc.update("UPDATE account_balance SET book_balance = book_balance - ?, "
                                    + "available_balance = available_balance - ?, updated_at = CURRENT_TIMESTAMP(6) "
                                    + "WHERE account_id = ?", amount, amount, request.accountId().toString());
                    AccountOperationVO result = operationResult(request.operationId(), request.accountId(),
                            AccountOperationType.DEBIT, amount, journalId);
                    postJournal(journalId, request.operationId(), request.accountId(), "DEBIT", null, amount,
                            customerLedger(request.accountId(), "CUSTOMER_AVAILABLE"), MERCHANT_SETTLEMENT);
                    audit(request.operationId(), actor, "FUNDS_DEBITED", "ACCOUNT", request.accountId(), null, "SUCCESS");
                    enqueue(request.operationId(), "FUNDS_DEBITED", "ACCOUNT", request.accountId().toString(), result);
                    return result;
                });
    }

    public AccountOperationVO reverse(ReverseFundsDTO request, String actor) {
        BigDecimal amount = AccountMoney.parsePositive(request.amount());
        return postFunds(request.operationId(), "REVERSAL", request, request.accountId(), amount, request.sourceType(),
                request.sourceRef(), request.originalOperationId(), actor, () -> {
                    AccountStatus status = lockAccount(request.accountId());
                    AccountOperationVO original = one("SELECT operation_id, account_id, operation_type, status, amount, "
                                    + "'CNY' AS currency, journal_id FROM account_operation WHERE operation_id = ? FOR UPDATE",
                            OPERATION_MAPPER, request.originalOperationId(), "Original operation was not found");
                    requireAllowed(original.operationType() == AccountOperationType.DEBIT
                                    && original.status() == OperationStatus.POSTED
                                    && original.accountId().equals(request.accountId()),
                            "Only a posted debit for this account can be reversed");
                    BigDecimal reversed = jdbc.queryForObject(
                            "SELECT COALESCE(SUM(amount), 0.00) FROM account_operation "
                                    + "WHERE original_operation_id = ? AND status = 'POSTED'",
                            BigDecimal.class, request.originalOperationId());
                    requireAllowed(reversed.add(amount).compareTo(new BigDecimal(original.amount())) <= 0,
                            "Cumulative reversals exceed the original debit");
                    UUID journalId = UUID.randomUUID();
                    boolean suspense = status == AccountStatus.CLOSED;
                    if (!suspense) {
                        ensureCapacity(request.accountId(), amount, true);
                        jdbc.update("UPDATE account_balance SET book_balance = book_balance + ?, "
                                        + "available_balance = available_balance + ?, updated_at = CURRENT_TIMESTAMP(6) "
                                        + "WHERE account_id = ?", amount, amount, request.accountId().toString());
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

    public AccountOperationVO getOperation(String operationId) {
        return one("SELECT operation_id, account_id, operation_type, status, amount, 'CNY' AS currency, journal_id "
                        + "FROM account_operation WHERE operation_id = ? AND account_id IS NOT NULL",
                OPERATION_MAPPER, operationId, "Account operation was not found");
    }

    public ReservationVO createReservation(CreateReservationDTO request, String actor) {
        BigDecimal amount = AccountMoney.parsePositive(request.amount());
        requireAllowed(request.expiresAt().isAfter(Instant.now()), "Reservation expiry must be in the future");
        return idempotent(request.operationId(), "RESERVATION", List.of(actor, request), request.accountId().toString(),
                ReservationVO.class, operationId -> {
            AccountStatus accountStatus = lockAccount(request.accountId());
            requireAllowed(accountStatus == AccountStatus.ACTIVE, "Account must be active for a new reservation");
            CardVO card = lockCard(request.cardId());
            requireAllowed(card.status() == CardStatus.ACTIVE, "Card must be active for a new reservation");
            requireAllowed(request.accountId().equals(card.accountId()), "Card is not bound to the reservation account");
            lockBalance(request.accountId());
            BigDecimal available = balance(request.accountId(), "available_balance");
            requireAllowed(available.compareTo(amount) >= 0, "Account has insufficient available balance");
            UUID reservationId = UUID.randomUUID();
            jdbc.update("UPDATE account_balance SET available_balance = available_balance - ?, "
                            + "reserved_balance = reserved_balance + ?, updated_at = CURRENT_TIMESTAMP(6) "
                            + "WHERE account_id = ?", amount, amount, request.accountId().toString());
            jdbc.update("INSERT INTO account_reservation (reservation_id, operation_id, account_id, card_id, "
                            + "device_id, currency, total_amount, remaining_amount, token_version, expires_at, status) "
                            + "VALUES (?, ?, ?, ?, ?, 'CNY', ?, ?, ?, ?, 'ACTIVE')",
                    reservationId.toString(), operationId, request.accountId().toString(), request.cardId().toString(),
                    request.deviceId(), amount, amount, request.tokenVersion(), Timestamp.from(request.expiresAt()));
            jdbc.update("UPDATE account_operation SET amount = ? WHERE operation_id = ?", amount, operationId);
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
                jdbc.update("UPDATE account_reservation SET status = 'NEED_REVIEW', updated_at = CURRENT_TIMESTAMP(6) "
                                + "WHERE reservation_id = ?", reservationId.toString());
                ReservationVO result = reservationById(reservationId);
                audit(operationId, actor, "RESERVATION_REVIEW_REQUIRED", "RESERVATION", reservationId,
                        request.reason(), "NEED_REVIEW");
                enqueue(operationId, "RESERVATION_REVIEW_REQUIRED", "RESERVATION", reservationId.toString(), result);
                return new IdempotentResult<>(result, current.accountId(), amount, null, "NEED_REVIEW");
            }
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
            jdbc.update("UPDATE account_balance SET book_balance = book_balance - ?, "
                            + "reserved_balance = reserved_balance - ?, updated_at = CURRENT_TIMESTAMP(6) "
                            + "WHERE account_id = ?", amount, amount, current.accountId().toString());
            jdbc.update("UPDATE account_reservation SET settled_amount = settled_amount + ?, remaining_amount = ?, "
                            + "status = ?, updated_at = CURRENT_TIMESTAMP(6) WHERE reservation_id = ?",
                    amount, newRemaining, nextStatus.name(), reservationId.toString());
            jdbc.update("UPDATE account_operation SET amount = ?, source_type = 'OFFLINE_SETTLEMENT', "
                            + "source_ref = ? WHERE operation_id = ?",
                    amount, request.sourceRef(), operationId);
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
            jdbc.update("UPDATE account_balance SET available_balance = available_balance + ?, "
                            + "reserved_balance = reserved_balance - ?, updated_at = CURRENT_TIMESTAMP(6) "
                            + "WHERE account_id = ?", amount, amount, current.accountId().toString());
            jdbc.update("UPDATE account_reservation SET released_amount = released_amount + ?, remaining_amount = ?, "
                            + "status = ?, updated_at = CURRENT_TIMESTAMP(6) WHERE reservation_id = ?",
                    amount, newRemaining, nextStatus.name(), reservationId.toString());
            jdbc.update("UPDATE account_operation SET amount = ? WHERE operation_id = ?", amount, operationId);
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
            jdbc.update("UPDATE account_operation SET amount = ?, original_operation_id = ?, source_type = ?, "
                            + "source_ref = ? WHERE operation_id = ?",
                    amount, originalOperationId, sourceType, sourceRef, id);
            AccountOperationVO result = posting.post();
            return new IdempotentResult<>(result, accountId, amount, result.journalId());
        }).value();
    }

    private <T> IdempotentResult<T> idempotent(String operationId, String type, Object request, String accountId,
            Class<T> resultType, IdempotentWork<T> work) {
        String digest = sha256(writeJson(List.of(type, request)));
        try {
            return transaction.execute(status -> {
                ExistingOperation existing = findOperation(operationId);
                if (existing != null) {
                    if (!existing.requestHash().equals(digest) || !existing.operationType().equals(type)) {
                        throw conflict("Operation identifier is already bound to different request content");
                    }
                    return readResult(existing.resultPayload(), resultType);
                }
                jdbc.update("INSERT INTO account_operation (operation_id, operation_type, request_hash, account_id, "
                                + "status, result_payload) VALUES (?, ?, ?, ?, 'PROCESSING', '{}')",
                        operationId, type, digest, accountId);
                IdempotentResult<T> result = work.apply(operationId);
                jdbc.update("UPDATE account_operation SET status = ?, result_payload = ?, account_id = ?, "
                                + "amount = COALESCE(?, amount), journal_id = COALESCE(?, journal_id) "
                                + "WHERE operation_id = ?",
                        result.status(), writeJson(result.value()),
                        result.accountId() == null ? accountId : result.accountId().toString(),
                        result.amount(), result.journalId() == null ? null : result.journalId().toString(), operationId);
                return result;
            });
        } catch (DuplicateKeyException exception) {
            ExistingOperation existing = findOperation(operationId);
            if (existing != null) {
                if (!existing.requestHash().equals(digest) || !existing.operationType().equals(type)) {
                    throw conflict("Operation identifier is already bound to different request content");
                }
                return readResult(existing.resultPayload(), resultType);
            }
            throw conflict("A unique account source or state constraint was violated");
        }
    }

    private ExistingOperation findOperation(String operationId) {
        return jdbc.query("SELECT operation_type, request_hash, result_payload FROM account_operation "
                        + "WHERE operation_id = ?",
                (rs, rowNum) -> new ExistingOperation(
                        rs.getString("operation_type"), rs.getString("request_hash"), rs.getString("result_payload")),
                operationId).stream().findFirst().orElse(null);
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
        return one("SELECT status FROM account_record WHERE account_id = ? FOR UPDATE",
                (rs, rowNum) -> AccountStatus.valueOf(rs.getString(1)), accountId.toString(), "Account was not found");
    }

    private CardVO lockCard(UUID cardId) {
        return one("SELECT c.card_id, c.issuer, c.status, ac.account_id FROM card_record c "
                        + "LEFT JOIN account_card ac ON ac.card_id = c.card_id WHERE c.card_id = ? FOR UPDATE",
                CARD_MAPPER, cardId.toString(), "Card was not found");
    }

    private CardVO cardById(UUID cardId) {
        return one("SELECT c.card_id, c.issuer, c.status, ac.account_id FROM card_record c "
                        + "LEFT JOIN account_card ac ON ac.card_id = c.card_id WHERE c.card_id = ?",
                CARD_MAPPER, cardId.toString(), "Card was not found");
    }

    private ReservationVO reservationById(UUID reservationId) {
        return reservationRecord(reservationId, false).view();
    }

    private ReservationRecord lockReservation(UUID reservationId) {
        return reservationRecord(reservationId, true);
    }

    private ReservationRecord reservationRecord(UUID reservationId, boolean lock) {
        String sql = "SELECT reservation_id, account_id, card_id, device_id, total_amount, settled_amount, "
                + "released_amount, remaining_amount, currency, token_version, expires_at, status "
                + "FROM account_reservation WHERE reservation_id = ?" + (lock ? " FOR UPDATE" : "");
        return one(sql, (rs, rowNum) -> {
            ReservationVO view = new ReservationVO(
                    UUID.fromString(rs.getString("reservation_id")), UUID.fromString(rs.getString("account_id")),
                    UUID.fromString(rs.getString("card_id")), rs.getString("device_id"),
                    AccountMoney.format(rs.getBigDecimal("total_amount")),
                    AccountMoney.format(rs.getBigDecimal("remaining_amount")),
                    CurrencyCode.valueOf(rs.getString("currency")), rs.getLong("token_version"),
                    rs.getTimestamp("expires_at").toInstant(), ReservationStatus.valueOf(rs.getString("status")));
            return new ReservationRecord(view, rs.getBigDecimal("settled_amount"), rs.getBigDecimal("released_amount"));
        }, reservationId.toString(), "Reservation was not found");
    }

    private void ensureClosable(UUID accountId, String currentOperationId) {
        lockBalance(accountId);
        BigDecimal book = balance(accountId, "book_balance");
        BigDecimal reserved = balance(accountId, "reserved_balance");
        int activeReservations = jdbc.queryForObject(
                "SELECT COUNT(*) FROM account_reservation WHERE account_id = ? AND remaining_amount > 0",
                Integer.class, accountId.toString());
        int boundCards = jdbc.queryForObject(
                "SELECT COUNT(*) FROM account_card ac JOIN card_record c ON c.card_id = ac.card_id "
                        + "WHERE ac.account_id = ? AND (c.status = 'ACTIVE' OR c.status = 'LOST' OR c.status = 'FROZEN')",
                Integer.class, accountId.toString());
        int pendingOperations = jdbc.queryForObject(
                "SELECT COUNT(*) FROM account_operation WHERE account_id = ? "
                        + "AND operation_id <> ? AND (status = 'PROCESSING' OR status = 'NEED_REVIEW')",
                Integer.class, accountId.toString(), currentOperationId);
        requireAllowed(book.signum() == 0 && reserved.signum() == 0 && activeReservations == 0
                && boundCards == 0 && pendingOperations == 0, "Account does not satisfy closure conditions");
    }

    private void lockBalance(UUID accountId) {
        one("SELECT account_id FROM account_balance WHERE account_id = ? FOR UPDATE",
                (rs, rowNum) -> rs.getString(1), accountId.toString(), "Account balance was not found");
    }

    private BigDecimal balance(UUID accountId, String column) {
        return jdbc.queryForObject("SELECT " + column + " FROM account_balance WHERE account_id = ?",
                BigDecimal.class, accountId.toString());
    }

    private void ensureCapacity(UUID accountId, BigDecimal amount, boolean includeBookBalance) {
        lockBalance(accountId);
        BigDecimal book = balance(accountId, "book_balance");
        BigDecimal available = balance(accountId, "available_balance");
        BigDecimal max = new BigDecimal("99999999999999999.99");
        requireAllowed(available.add(amount).compareTo(max) <= 0
                        && (!includeBookBalance || book.add(amount).compareTo(max) <= 0),
                "Account balance exceeds database precision");
    }

    private void createCustomerLedgerAccounts(UUID accountId) {
        jdbc.update("INSERT INTO ledger_account (ledger_account_id, account_type, account_id, currency) "
                        + "VALUES (?, 'CUSTOMER_AVAILABLE', ?, 'CNY')",
                UUID.randomUUID().toString(), accountId.toString());
        jdbc.update("INSERT INTO ledger_account (ledger_account_id, account_type, account_id, currency) "
                        + "VALUES (?, 'CUSTOMER_RESERVED', ?, 'CNY')",
                UUID.randomUUID().toString(), accountId.toString());
    }

    private String customerLedger(UUID accountId, String type) {
        return one("SELECT ledger_account_id FROM ledger_account WHERE account_id = ? AND account_type = ?",
                (rs, rowNum) -> rs.getString(1), accountId.toString(), type, "Customer ledger account was not found");
    }

    private void postJournal(UUID journalId, String operationId, UUID accountId, String type,
            String originalOperationId, BigDecimal amount, String debitLedger, String creditLedger) {
        jdbc.update("INSERT INTO account_journal (journal_id, operation_id, account_id, operation_type, "
                        + "original_operation_id, amount, currency) VALUES (?, ?, ?, ?, ?, ?, 'CNY')",
                journalId.toString(), operationId, accountId.toString(), type, originalOperationId, amount);
        insertJournalLine(journalId, 1, debitLedger, amount, BigDecimal.ZERO);
        insertJournalLine(journalId, 2, creditLedger, BigDecimal.ZERO, amount);
    }

    private void insertJournalLine(UUID journalId, int lineNo, String ledgerId, BigDecimal debit, BigDecimal credit) {
        jdbc.update("INSERT INTO account_journal_line (journal_id, line_no, ledger_account_id, debit_amount, credit_amount) "
                        + "VALUES (?, ?, ?, ?, ?)",
                journalId.toString(), lineNo, ledgerId, debit, credit);
    }

    private AccountOperationVO operationResult(String operationId, UUID accountId,
            AccountOperationType type, BigDecimal amount, UUID journalId) {
        return new AccountOperationVO(operationId, accountId, type, OperationStatus.POSTED,
                AccountMoney.format(amount), CurrencyCode.CNY, journalId);
    }

    private void audit(String operationId, String actor, String action, String entityType, UUID entityId,
            String reason, String outcome) {
        jdbc.update("INSERT INTO account_audit (audit_id, operation_id, actor_service, action, entity_type, "
                        + "entity_id, reason, outcome, trace_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID().toString(), operationId, actor, action, entityType, entityId.toString(), reason,
                outcome, org.slf4j.MDC.get("traceId"));
    }

    private void enqueue(String operationId, String eventType, String aggregateType, String aggregateId, Object payload) {
        jdbc.update("INSERT INTO account_outbox (event_id, operation_id, event_type, schema_version, "
                        + "aggregate_type, aggregate_id, payload) VALUES (?, ?, ?, 1, ?, ?, ?)",
                UUID.randomUUID().toString(), operationId, eventType, aggregateType, aggregateId, writeJson(payload));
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

    private <T> T one(String sql, RowMapper<T> mapper, Object parameter, String missingMessage) {
        return one(sql, mapper, new Object[] {parameter}, missingMessage);
    }

    private <T> T one(String sql, RowMapper<T> mapper, String first, String second, String missingMessage) {
        return one(sql, mapper, new Object[] {first, second}, missingMessage);
    }

    private <T> T one(String sql, RowMapper<T> mapper, Object[] parameters, String missingMessage) {
        List<T> rows = jdbc.query(sql, mapper, parameters);
        if (rows.isEmpty()) throw notFound(missingMessage);
        return rows.getFirst();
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

    private static AccountVO account(ResultSet rs, int rowNum) throws SQLException {
        return new AccountVO(UUID.fromString(rs.getString("account_id")), rs.getString("subject_source"),
                rs.getString("subject_ref"), AccountStatus.valueOf(rs.getString("status")),
                CurrencyCode.valueOf(rs.getString("currency")));
    }

    private static CardVO card(ResultSet rs, int rowNum) throws SQLException {
        String accountId = rs.getString("account_id");
        return new CardVO(UUID.fromString(rs.getString("card_id")), rs.getString("issuer"),
                CardStatus.valueOf(rs.getString("status")), accountId == null ? null : UUID.fromString(accountId));
    }

    private static AccountOperationVO operation(ResultSet rs, int rowNum) throws SQLException {
        String journalId = rs.getString("journal_id");
        String amount = rs.getString("amount");
        return new AccountOperationVO(rs.getString("operation_id"), UUID.fromString(rs.getString("account_id")),
                AccountOperationType.valueOf(rs.getString("operation_type")),
                OperationStatus.valueOf(rs.getString("status")), amount,
                CurrencyCode.valueOf(rs.getString("currency")), journalId == null ? null : UUID.fromString(journalId));
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }

    private record ExistingOperation(String operationType, String requestHash, String resultPayload) {
    }

    private record IdempotentResult<T>(T value, UUID accountId, BigDecimal amount, UUID journalId, String status) {
        private IdempotentResult(T value, UUID accountId, BigDecimal amount, UUID journalId) {
            this(value, accountId, amount, journalId, "POSTED");
        }
    }

    private record ReservationRecord(ReservationVO view, BigDecimal settledAmount, BigDecimal releasedAmount) {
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
