package com.onecard.account.mapper;

import com.onecard.account.api.dto.AccountBalanceVO;
import com.onecard.account.api.dto.AccountOperationType;
import com.onecard.account.api.dto.AccountOperationVO;
import com.onecard.account.api.dto.AccountStatus;
import com.onecard.account.api.dto.AccountVO;
import com.onecard.account.api.dto.CardStatus;
import com.onecard.account.api.dto.CardVO;
import com.onecard.account.api.dto.CreateAccountDTO;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.OperationStatus;
import com.onecard.account.api.dto.ReservationStatus;
import com.onecard.account.api.dto.ReservationVO;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

@org.springframework.stereotype.Repository
public class AccountDataMapper {
    private final JdbcTemplate jdbc;

    public AccountDataMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void createAccount(UUID accountId, CreateAccountDTO request) {
        jdbc.update("INSERT INTO account_record (account_id, subject_source, subject_ref, currency, status) "
                        + "VALUES (?, ?, ?, 'CNY', 'ACTIVE')",
                accountId.toString(), request.subjectSource(), request.subjectRef());
        jdbc.update("INSERT INTO account_balance (account_id) VALUES (?)", accountId.toString());
    }

    public Optional<AccountBalanceVO> findBalance(UUID accountId) {
        return jdbc.query("SELECT a.account_id, a.currency, b.book_balance, b.available_balance, b.reserved_balance "
                        + "FROM account_record a JOIN account_balance b ON b.account_id = a.account_id "
                        + "WHERE a.account_id = ?",
                (rs, rowNum) -> new AccountBalanceVO(UUID.fromString(rs.getString("account_id")),
                        CurrencyCode.valueOf(rs.getString("currency")), format(rs.getBigDecimal("book_balance")),
                        format(rs.getBigDecimal("available_balance")), format(rs.getBigDecimal("reserved_balance"))),
                accountId.toString()).stream().findFirst();
    }

    public void updateAccountStatus(UUID accountId, AccountStatus status) {
        jdbc.update("UPDATE account_record SET status = ?, updated_at = CURRENT_TIMESTAMP(6) WHERE account_id = ?",
                status.name(), accountId.toString());
    }

    public void createCard(UUID cardId, String issuer, String tokenHash) {
        jdbc.update("INSERT INTO card_record (card_id, issuer, token_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
                cardId.toString(), issuer, tokenHash);
    }

    public void updateCardStatus(UUID cardId, CardStatus status) {
        jdbc.update("UPDATE card_record SET status = ?, updated_at = CURRENT_TIMESTAMP(6) WHERE card_id = ?",
                status.name(), cardId.toString());
    }

    public void creditBalance(UUID accountId, BigDecimal amount) {
        jdbc.update("UPDATE account_balance SET book_balance = book_balance + ?, "
                        + "available_balance = available_balance + ?, updated_at = CURRENT_TIMESTAMP(6) "
                        + "WHERE account_id = ?", amount, amount, accountId.toString());
    }

    public void debitBalance(UUID accountId, BigDecimal amount) {
        jdbc.update("UPDATE account_balance SET book_balance = book_balance - ?, "
                        + "available_balance = available_balance - ?, updated_at = CURRENT_TIMESTAMP(6) "
                        + "WHERE account_id = ?", amount, amount, accountId.toString());
    }

    public void debitBalance(UUID accountId, BigDecimal amount, BigDecimal availableAmount, BigDecimal reservedAmount) {
        jdbc.update("UPDATE account_balance SET book_balance = book_balance - ?, "
                        + "available_balance = available_balance - ?, reserved_balance = reserved_balance - ?, "
                        + "updated_at = CURRENT_TIMESTAMP(6) WHERE account_id = ?",
                amount, availableAmount, reservedAmount, accountId.toString());
    }

    public boolean hasCardBinding(UUID cardId) {
        return !jdbc.queryForList("SELECT card_id FROM account_card WHERE card_id = ?", cardId.toString()).isEmpty();
    }

    public void bindCard(UUID accountId, UUID cardId) {
        jdbc.update("INSERT INTO account_card (card_id, account_id) VALUES (?, ?)",
                cardId.toString(), accountId.toString());
    }

    public int unbindCard(UUID accountId, UUID cardId) {
        return jdbc.update("DELETE FROM account_card WHERE account_id = ? AND card_id = ?",
                accountId.toString(), cardId.toString());
    }

    public AccountOperationVO findOperation(String operationId, boolean requireAccount, boolean lock) {
        String accountClause = requireAccount ? " AND account_id IS NOT NULL" : "";
        return jdbc.query("SELECT operation_id, account_id, operation_type, status, amount, 'CNY' AS currency, journal_id "
                        + "FROM account_operation WHERE operation_id = ? "
                        + "AND (operation_type <> 'DEBIT_COMMAND' OR status = 'POSTED')"
                        + accountClause + (lock ? " FOR UPDATE" : ""),
                AccountDataMapper::operation, operationId).stream().findFirst().orElse(null);
    }

    public BigDecimal reversedAmount(String originalOperationId) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(amount), 0.00) FROM account_operation "
                        + "WHERE original_operation_id = ? AND status = 'POSTED'",
                BigDecimal.class, originalOperationId);
    }

    public void updateOperationForFunds(String operationId, BigDecimal amount, String originalOperationId,
            String sourceType, String sourceRef) {
        jdbc.update("UPDATE account_operation SET amount = ?, original_operation_id = ?, source_type = ?, "
                        + "source_ref = ? WHERE operation_id = ?",
                amount, originalOperationId, sourceType, sourceRef, operationId);
    }

    public void updateOperationAmount(String operationId, BigDecimal amount) {
        jdbc.update("UPDATE account_operation SET amount = ? WHERE operation_id = ?", amount, operationId);
    }

    public void updateOperationSource(String operationId, BigDecimal amount, String sourceRef) {
        jdbc.update("UPDATE account_operation SET amount = ?, source_type = 'OFFLINE_SETTLEMENT', "
                        + "source_ref = ? WHERE operation_id = ?", amount, sourceRef, operationId);
    }

    public void debitReservedBalance(UUID accountId, BigDecimal amount) {
        jdbc.update("UPDATE account_balance SET book_balance = book_balance - ?, "
                        + "reserved_balance = reserved_balance - ?, updated_at = CURRENT_TIMESTAMP(6) "
                        + "WHERE account_id = ?", amount, amount, accountId.toString());
    }

    public void reserveBalance(UUID accountId, BigDecimal amount) {
        jdbc.update("UPDATE account_balance SET available_balance = available_balance - ?, "
                        + "reserved_balance = reserved_balance + ?, updated_at = CURRENT_TIMESTAMP(6) "
                        + "WHERE account_id = ?", amount, amount, accountId.toString());
    }

    public void releaseBalance(UUID accountId, BigDecimal amount) {
        jdbc.update("UPDATE account_balance SET available_balance = available_balance + ?, "
                        + "reserved_balance = reserved_balance - ?, updated_at = CURRENT_TIMESTAMP(6) "
                        + "WHERE account_id = ?", amount, amount, accountId.toString());
    }

    public void settleReservation(UUID reservationId, BigDecimal amount, BigDecimal remaining, ReservationStatus status) {
        jdbc.update("UPDATE account_reservation SET settled_amount = settled_amount + ?, remaining_amount = ?, "
                        + "status = ?, updated_at = CURRENT_TIMESTAMP(6) WHERE reservation_id = ?",
                amount, remaining, status.name(), reservationId.toString());
    }

    public void releaseReservation(UUID reservationId, BigDecimal amount, BigDecimal remaining, ReservationStatus status) {
        jdbc.update("UPDATE account_reservation SET released_amount = released_amount + ?, remaining_amount = ?, "
                        + "status = ?, updated_at = CURRENT_TIMESTAMP(6) WHERE reservation_id = ?",
                amount, remaining, status.name(), reservationId.toString());
    }

    public void markReservationForReview(UUID reservationId) {
        jdbc.update("UPDATE account_reservation SET status = 'NEED_REVIEW', updated_at = CURRENT_TIMESTAMP(6) "
                        + "WHERE reservation_id = ?", reservationId.toString());
    }

    public void createReservation(UUID reservationId, String operationId, UUID accountId, UUID cardId,
            String deviceId, BigDecimal amount, long tokenVersion, Timestamp expiresAt) {
        jdbc.update("INSERT INTO account_reservation (reservation_id, operation_id, account_id, card_id, "
                        + "device_id, currency, total_amount, remaining_amount, token_version, expires_at, status) "
                        + "VALUES (?, ?, ?, ?, ?, 'CNY', ?, ?, ?, ?, 'ACTIVE')",
                reservationId.toString(), operationId, accountId.toString(), cardId.toString(), deviceId,
                amount, amount, tokenVersion, expiresAt);
    }

    public AccountStatus lockAccount(UUID accountId) {
        return jdbc.query("SELECT status FROM account_record WHERE account_id = ? FOR UPDATE",
                (rs, rowNum) -> AccountStatus.valueOf(rs.getString(1)), accountId.toString()).stream()
                .findFirst().orElse(null);
    }

    public ReservationRecord findReservation(UUID reservationId, boolean lock) {
        String sql = "SELECT reservation_id, account_id, card_id, device_id, total_amount, settled_amount, "
                + "released_amount, remaining_amount, currency, token_version, expires_at, status "
                + "FROM account_reservation WHERE reservation_id = ?" + (lock ? " FOR UPDATE" : "");
        return jdbc.query(sql, (rs, rowNum) -> {
            ReservationVO view = new ReservationVO(UUID.fromString(rs.getString("reservation_id")),
                    UUID.fromString(rs.getString("account_id")), UUID.fromString(rs.getString("card_id")),
                    rs.getString("device_id"), format(rs.getBigDecimal("total_amount")),
                    format(rs.getBigDecimal("remaining_amount")), CurrencyCode.valueOf(rs.getString("currency")),
                    rs.getLong("token_version"), rs.getTimestamp("expires_at") == null
                            ? null : rs.getTimestamp("expires_at").toInstant(),
                    ReservationStatus.valueOf(rs.getString("status")));
            return new ReservationRecord(view, rs.getBigDecimal("settled_amount"),
                    rs.getBigDecimal("released_amount"));
        }, reservationId.toString()).stream().findFirst().orElse(null);
    }

    public int activeReservations(UUID accountId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM account_reservation "
                        + "WHERE account_id = ? AND remaining_amount > 0", Integer.class, accountId.toString());
    }

    public int boundCards(UUID accountId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM account_card ac JOIN card_record c ON c.card_id = ac.card_id "
                        + "WHERE ac.account_id = ? AND (c.status = 'ACTIVE' OR c.status = 'LOST' OR c.status = 'FROZEN')",
                Integer.class, accountId.toString());
    }

    public int pendingOperations(UUID accountId, String operationId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM account_operation WHERE account_id = ? "
                        + "AND operation_id <> ? AND (status = 'PROCESSING' OR status = 'NEED_REVIEW')",
                Integer.class, accountId.toString(), operationId);
    }

    public LockedBalance lockBalance(UUID accountId) {
        return jdbc.query("SELECT book_balance, available_balance, reserved_balance FROM account_balance "
                        + "WHERE account_id = ? FOR UPDATE",
                (rs, rowNum) -> new LockedBalance(rs.getBigDecimal("book_balance"),
                        rs.getBigDecimal("available_balance"), rs.getBigDecimal("reserved_balance")),
                accountId.toString()).stream().findFirst().orElse(null);
    }

    private static AccountOperationVO operation(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        String journalId = rs.getString("journal_id");
        return new AccountOperationVO(rs.getString("operation_id"), UUID.fromString(rs.getString("account_id")),
                "DEBIT_COMMAND".equals(rs.getString("operation_type")) ? AccountOperationType.DEBIT
                        : AccountOperationType.valueOf(rs.getString("operation_type")),
                OperationStatus.valueOf(rs.getString("status")), rs.getString("amount"),
                CurrencyCode.valueOf(rs.getString("currency")),
                journalId == null ? null : UUID.fromString(journalId));
    }

    private static String format(BigDecimal value) {
        return value.setScale(2).toPlainString();
    }

    public record LockedBalance(BigDecimal book, BigDecimal available, BigDecimal reserved) {
    }

    public ClosureRefundGuard activeClosureRefund(UUID accountId) {
        return jdbc.query("SELECT operation_id, payment_id, original_operation_id, amount, state, failure_code "
                        + "FROM account_closure_refund_guard WHERE account_id = ? AND state = 'HELD' FOR UPDATE",
                (rs, row) -> new ClosureRefundGuard(rs.getString(1), UUID.fromString(rs.getString(2)),
                        rs.getString(3), rs.getBigDecimal(4), rs.getString(5), rs.getString(6)), accountId.toString())
                .stream().findFirst().orElse(null);
    }

    public ClosureRefundGuard closureRefund(UUID accountId, String operationId) {
        return jdbc.query("SELECT operation_id, payment_id, original_operation_id, amount, state, failure_code "
                        + "FROM account_closure_refund_guard WHERE account_id = ? AND operation_id = ? FOR UPDATE",
                (rs, row) -> new ClosureRefundGuard(rs.getString(1), UUID.fromString(rs.getString(2)),
                        rs.getString(3), rs.getBigDecimal(4), rs.getString(5), rs.getString(6)), accountId.toString(), operationId)
                .stream().findFirst().orElse(null);
    }

    public void recordClosureRefund(UUID accountId, UUID paymentId, String operationId, String originalId, BigDecimal amount,
            String failureCode) {
        jdbc.update("INSERT INTO account_closure_refund_guard "
                        + "(account_id, payment_id, operation_id, original_operation_id, amount, state, failure_code) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                accountId.toString(), paymentId.toString(), operationId, originalId, amount,
                failureCode == null ? "HELD" : "REJECTED", failureCode);
    }

    public void finishClosureRefund(UUID accountId, String operationId, String state) {
        jdbc.update("UPDATE account_closure_refund_guard SET state = ?, update_time = CURRENT_TIMESTAMP(6) "
                        + "WHERE account_id = ? AND operation_id = ? AND state = 'HELD'",
                state, accountId.toString(), operationId);
    }

    public record ClosureRefundGuard(String operationId, UUID paymentId, String originalOperationId, BigDecimal amount,
            String state, String failureCode) { }

    public record ReservationRecord(ReservationVO view, BigDecimal settledAmount, BigDecimal releasedAmount) {
    }
}
