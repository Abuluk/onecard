package com.onecard.transaction.mapper;

import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.transaction.api.dto.TransactionCreditDTO;
import com.onecard.transaction.api.dto.TransactionCreditOutcomeDTO;
import com.onecard.transaction.entity.TransactionCredit;
import com.onecard.transaction.entity.TransactionCredit.State;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class TransactionCreditMapper {
    private static final String COLUMNS = "operation_id, account_id, amount, currency, source_type, source_ref, state, journal_id, account_reason";
    private final JdbcTemplate jdbc;

    public TransactionCreditMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(TransactionCreditDTO request, Instant now) {
        jdbc.update("INSERT INTO transaction_credit (operation_id, account_id, amount, currency, source_type, source_ref, "
                        + "state, create_time, update_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                request.operationId(), request.accountId().toString(), new BigDecimal(request.amount()),
                request.currency().name(), request.sourceType(), request.sourceRef(), State.CREDIT_PENDING.name(),
                Timestamp.from(now), Timestamp.from(now));
    }

    public TransactionCredit find(String operationId) {
        List<TransactionCredit> rows = jdbc.query("SELECT " + COLUMNS + " FROM transaction_credit WHERE operation_id = ?",
                TransactionCreditMapper::map, operationId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public boolean recordOutcome(String operationId, State expected, TransactionCreditOutcomeDTO outcome, State next,
            Instant now) {
        return jdbc.update("UPDATE transaction_credit SET state = ?, journal_id = ?, account_reason = ?, update_time = ? "
                        + "WHERE operation_id = ? AND state = ?", next.name(),
                outcome.journalId() == null ? null : outcome.journalId().toString(), outcome.reason(),
                Timestamp.from(now), operationId, expected.name()) == 1;
    }

    private static TransactionCredit map(java.sql.ResultSet rs, int rowNumber) throws java.sql.SQLException {
        String journalId = rs.getString("journal_id");
        return new TransactionCredit(rs.getString("operation_id"), UUID.fromString(rs.getString("account_id")),
                rs.getBigDecimal("amount"), CurrencyCode.valueOf(rs.getString("currency")),
                rs.getString("source_type"), rs.getString("source_ref"), State.valueOf(rs.getString("state")),
                journalId == null ? null : UUID.fromString(journalId), rs.getString("account_reason"));
    }
}
