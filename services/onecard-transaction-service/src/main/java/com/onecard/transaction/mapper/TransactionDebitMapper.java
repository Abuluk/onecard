package com.onecard.transaction.mapper;

import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.DebitFundsDTO;
import com.onecard.transaction.entity.TransactionDebit;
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
            + "occurred_at, state, journal_id, risk_reason";
    private final JdbcTemplate jdbc;

    public TransactionDebitMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(DebitFundsDTO debit, Instant now) {
        jdbc.update("INSERT INTO transaction_debit (operation_id, account_id, card_id, amount, currency, source_type, "
                        + "source_ref, occurred_at, state, create_time, update_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                debit.operationId(), debit.accountId().toString(), debit.cardId().toString(), new BigDecimal(debit.amount()),
                debit.currency().name(), debit.sourceType(), debit.sourceRef(), Timestamp.from(now),
                TransactionDebit.State.RISK_PENDING.name(), Timestamp.from(now), Timestamp.from(now));
    }

    public TransactionDebit find(String operationId) {
        List<TransactionDebit> rows = jdbc.query("SELECT " + COLUMNS + " FROM transaction_debit WHERE operation_id = ?",
                TransactionDebitMapper::map, operationId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public List<TransactionDebit> pendingAfter(String operationId, int limit) {
        return jdbc.query("SELECT " + COLUMNS + " FROM transaction_debit WHERE state IN "
                        + "('RISK_PENDING', 'DEBIT_PENDING', 'DEBIT_UNKNOWN', 'POSTED_PENDING_CONFIRMATION') "
                        + "AND operation_id > ? ORDER BY operation_id ASC LIMIT ?",
                TransactionDebitMapper::map, operationId, limit);
    }

    public boolean transition(String operationId, TransactionDebit.State expected, TransactionDebit.State next,
            UUID journalId, String riskReason, Instant now) {
        return jdbc.update("UPDATE transaction_debit SET state = ?, journal_id = COALESCE(?, journal_id), "
                        + "risk_reason = COALESCE(?, risk_reason), update_time = ? "
                        + "WHERE operation_id = ? AND state = ?", next.name(),
                journalId == null ? null : journalId.toString(), riskReason, Timestamp.from(now), operationId, expected.name()) == 1;
    }

    private static TransactionDebit map(java.sql.ResultSet rs, int rowNumber) throws java.sql.SQLException {
        String journalId = rs.getString("journal_id");
        return new TransactionDebit(rs.getString("operation_id"), UUID.fromString(rs.getString("account_id")),
                UUID.fromString(rs.getString("card_id")), rs.getBigDecimal("amount"),
                CurrencyCode.valueOf(rs.getString("currency")), rs.getString("source_type"), rs.getString("source_ref"),
                rs.getTimestamp("occurred_at").toInstant(), TransactionDebit.State.valueOf(rs.getString("state")),
                journalId == null ? null : UUID.fromString(journalId), rs.getString("risk_reason"));
    }
}
