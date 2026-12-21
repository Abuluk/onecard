package com.onecard.transaction.mapper;

import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.DebitFundsDTO;
import com.onecard.transaction.entity.TransactionDebit;
import com.onecard.transaction.vo.AdminTransactionVO;
import com.onecard.transaction.vo.TransactionAdminSummaryVO;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class TransactionDebitMapper {
    private static final String COLUMNS = "operation_id, account_id, card_id, amount, currency, source_type, source_ref, "
            + "occurred_at, state, journal_id, risk_reason, account_protocol, account_reason, reservation_id, device_id, token_version";
    private final JdbcTemplate jdbc;

    public TransactionDebitMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(DebitFundsDTO debit, Instant now) {
        jdbc.update("INSERT INTO transaction_debit (operation_id, account_id, card_id, amount, currency, source_type, "
                        + "source_ref, occurred_at, state, account_protocol, reservation_id, device_id, token_version, "
                        + "create_time, update_time, recovery_after) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'COMMAND', ?, ?, ?, ?, ?, ?)",
                debit.operationId(), debit.accountId().toString(), debit.cardId().toString(), new BigDecimal(debit.amount()),
                debit.currency().name(), debit.sourceType(), debit.sourceRef(), Timestamp.from(now),
                TransactionDebit.State.RISK_PENDING.name(),
                debit.reservationId() == null ? null : debit.reservationId().toString(), debit.deviceId(),
                debit.tokenVersion(), Timestamp.from(now), Timestamp.from(now), Timestamp.from(now.plusSeconds(30)));
    }

    public TransactionDebit find(String operationId) {
        List<TransactionDebit> rows = jdbc.query("SELECT " + COLUMNS + " FROM transaction_debit WHERE operation_id = ?",
                TransactionDebitMapper::map, operationId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public List<TransactionDebit> findCompletedByAccount(UUID accountId, int limit, long offset) {
        return jdbc.query("SELECT " + COLUMNS + " FROM transaction_debit "
                        + "WHERE account_id = ? AND state = 'COMPLETED' "
                        + "ORDER BY occurred_at DESC, operation_id DESC LIMIT ? OFFSET ?",
                TransactionDebitMapper::map, accountId.toString(), limit, offset);
    }

    public long countCompletedByAccount(UUID accountId) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM transaction_debit "
                + "WHERE account_id = ? AND state = 'COMPLETED'", Long.class, accountId.toString());
        return count == null ? 0 : count;
    }

    public List<AdminTransactionVO> findCompletedForAdmin(String search, int limit, long offset) {
        StringBuilder sql = new StringBuilder("SELECT operation_id, account_id, card_id, amount, currency, "
                + "source_type, source_ref, occurred_at, state FROM transaction_debit WHERE state = 'COMPLETED'");
        List<Object> parameters = new java.util.ArrayList<>();
        if (search != null && !search.isBlank()) {
            String pattern = "%" + search.trim() + "%";
            sql.append(" AND (operation_id LIKE ? OR account_id LIKE ? OR source_type LIKE ? OR source_ref LIKE ?)");
            parameters.add(pattern);
            parameters.add(pattern);
            parameters.add(pattern);
            parameters.add(pattern);
        }
        sql.append(" ORDER BY occurred_at DESC, operation_id DESC LIMIT ? OFFSET ?");
        parameters.add(limit);
        parameters.add(offset);
        return jdbc.query(sql.toString(), (rs, row) -> new AdminTransactionVO(rs.getString("operation_id"),
                UUID.fromString(rs.getString("account_id")), UUID.fromString(rs.getString("card_id")),
                rs.getBigDecimal("amount").toPlainString(), CurrencyCode.valueOf(rs.getString("currency")),
                rs.getString("source_type"), rs.getString("source_ref"), rs.getTimestamp("occurred_at").toInstant(),
                rs.getString("state")), parameters.toArray());
    }

    public long countCompletedForAdmin(String search) {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM transaction_debit WHERE state = 'COMPLETED'");
        List<Object> parameters = new java.util.ArrayList<>();
        if (search != null && !search.isBlank()) {
            String pattern = "%" + search.trim() + "%";
            sql.append(" AND (operation_id LIKE ? OR account_id LIKE ? OR source_type LIKE ? OR source_ref LIKE ?)");
            parameters.add(pattern);
            parameters.add(pattern);
            parameters.add(pattern);
            parameters.add(pattern);
        }
        Long count = jdbc.queryForObject(sql.toString(), Long.class, parameters.toArray());
        return count == null ? 0 : count;
    }

    public TransactionAdminSummaryVO completedSummary(Instant from, Instant to) {
        return jdbc.queryForObject("SELECT COUNT(*) AS completed_count, COALESCE(SUM(amount), 0) AS completed_amount "
                        + "FROM transaction_debit WHERE state = 'COMPLETED' AND occurred_at >= ? AND occurred_at < ?",
                (rs, row) -> new TransactionAdminSummaryVO(rs.getLong("completed_count"),
                        rs.getBigDecimal("completed_amount").setScale(2).toPlainString()),
                Timestamp.from(from), Timestamp.from(to));
    }

    public List<TransactionDebit> pendingAfter(String operationId, int limit) {
        return jdbc.query("SELECT " + COLUMNS + " FROM transaction_debit WHERE state IN "
                        + "('RISK_PENDING', 'DEBIT_PENDING', 'DEBIT_UNKNOWN', 'POSTED_PENDING_CONFIRMATION', "
                        + "'REJECTED_PENDING_CONFIRMATION') "
                        + "AND operation_id > ? ORDER BY operation_id ASC LIMIT ?",
                TransactionDebitMapper::map, operationId, limit);
    }

    public boolean transition(String operationId, TransactionDebit.State expected, TransactionDebit.State next,
            UUID journalId, String riskReason, String accountReason, Instant now) {
        return jdbc.update("UPDATE transaction_debit SET state = ?, journal_id = COALESCE(?, journal_id), "
                        + "risk_reason = COALESCE(?, risk_reason), account_reason = COALESCE(?, account_reason), update_time = ? "
                        + "WHERE operation_id = ? AND state = ?", next.name(),
                journalId == null ? null : journalId.toString(), riskReason, accountReason, Timestamp.from(now),
                operationId, expected.name()) == 1;
    }

    public String nextRecovery(Instant now) {
        List<String> rows = nextRecoveryBatch(now, 1);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public List<String> nextRecoveryBatch(Instant now, int limit) {
        if (limit < 1 || limit > 128) throw new IllegalArgumentException("Recovery batch must be 1..128");
        return jdbc.query("SELECT operation_id FROM transaction_debit WHERE state IN "
                        + "('RISK_PENDING', 'DEBIT_PENDING', 'DEBIT_UNKNOWN', 'POSTED_PENDING_CONFIRMATION', "
                        + "'REJECTED_PENDING_CONFIRMATION') AND (recovery_after IS NULL OR recovery_after <= ?) "
                        + "ORDER BY recovery_after ASC, update_time ASC, operation_id ASC LIMIT ?",
                (rs, row) -> rs.getString(1), Timestamp.from(now), limit);
    }

    public boolean claimRecovery(String operationId, Instant now, Instant leaseUntil) {
        return jdbc.update("UPDATE transaction_debit SET recovery_after = ? WHERE operation_id = ? "
                        + "AND state IN ('RISK_PENDING', 'DEBIT_PENDING', 'DEBIT_UNKNOWN', "
                        + "'POSTED_PENDING_CONFIRMATION', 'REJECTED_PENDING_CONFIRMATION') "
                        + "AND (recovery_after IS NULL OR recovery_after <= ?)",
                Timestamp.from(leaseUntil), operationId, Timestamp.from(now)) == 1;
    }

    public boolean completeRecovery(String operationId, Instant leaseUntil, Instant retryAt) {
        return jdbc.update("UPDATE transaction_debit SET recovery_after = ? WHERE operation_id = ? AND recovery_after = ?",
                Timestamp.from(retryAt), operationId, Timestamp.from(leaseUntil)) == 1;
    }

    private static TransactionDebit map(java.sql.ResultSet rs, int rowNumber) throws java.sql.SQLException {
        String journalId = rs.getString("journal_id");
        String reservationId = rs.getString("reservation_id");
        long tokenVersion = rs.getLong("token_version");
        Long nullableTokenVersion = rs.wasNull() ? null : tokenVersion;
        return new TransactionDebit(rs.getString("operation_id"), UUID.fromString(rs.getString("account_id")),
                UUID.fromString(rs.getString("card_id")), rs.getBigDecimal("amount"),
                CurrencyCode.valueOf(rs.getString("currency")), rs.getString("source_type"), rs.getString("source_ref"),
                rs.getTimestamp("occurred_at").toInstant(), TransactionDebit.State.valueOf(rs.getString("state")),
                journalId == null ? null : UUID.fromString(journalId), rs.getString("risk_reason"),
                TransactionDebit.AccountProtocol.valueOf(rs.getString("account_protocol")), rs.getString("account_reason"),
                reservationId == null ? null : UUID.fromString(reservationId), rs.getString("device_id"),
                nullableTokenVersion);
    }
}
