package com.onecard.payment.mapper;

import com.onecard.payment.api.dto.PaymentCreditConfirmationDTO;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.entity.PaymentCredit;
import com.onecard.payment.entity.PaymentCredit.State;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PaymentCreditMapper {
    private static final String COLUMNS = "operation_id, account_id, amount, currency, source_type, source_ref, state, "
            + "account_journal_id, transaction_state";
    private final JdbcTemplate jdbc;

    public PaymentCreditMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(PaymentCreditConfirmationDTO request, Instant now) {
        jdbc.update("INSERT INTO payment_credit (operation_id, account_id, amount, currency, source_type, source_ref, "
                        + "state, create_time, update_time, recovery_after) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                request.operationId(), request.accountId().toString(), new BigDecimal(request.amount()),
                request.currency().name(), request.sourceType(), request.sourceRef(), State.PENDING.name(),
                Timestamp.from(now), Timestamp.from(now), Timestamp.from(now));
    }

    public PaymentCredit find(String operationId) {
        List<PaymentCredit> rows = jdbc.query("SELECT " + COLUMNS + " FROM payment_credit WHERE operation_id = ?",
                PaymentCreditMapper::map, operationId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public boolean transition(String operationId, State expected, State next, UUID journalId, String transactionState,
            Instant now) {
        return jdbc.update("UPDATE payment_credit SET state = ?, account_journal_id = COALESCE(?, account_journal_id), "
                        + "transaction_state = COALESCE(?, transaction_state), update_time = ?, recovery_after = ? "
                        + "WHERE operation_id = ? AND state = ?", next.name(),
                journalId == null ? null : journalId.toString(), transactionState, Timestamp.from(now),
                Timestamp.from(now), operationId, expected.name()) == 1;
    }

    public List<String> nextRecoveryBatch(Instant now, int limit) {
        if (limit < 1 || limit > 128) throw new IllegalArgumentException("Recovery batch must be 1..128");
        return jdbc.query("SELECT operation_id FROM payment_credit WHERE state IN ('PENDING', 'TRANSACTION_UNKNOWN', "
                        + "'ACCOUNT_UNKNOWN', 'ACCOUNT_POSTED') AND recovery_after <= ? "
                        + "ORDER BY update_time ASC, operation_id ASC LIMIT ?",
                (rs, rowNumber) -> rs.getString(1), Timestamp.from(now), limit);
    }

    public boolean claimRecovery(String operationId, Instant now, Instant leaseUntil) {
        return jdbc.update("UPDATE payment_credit SET recovery_after = ? WHERE operation_id = ? "
                        + "AND state IN ('PENDING', 'TRANSACTION_UNKNOWN', 'ACCOUNT_UNKNOWN', 'ACCOUNT_POSTED') "
                        + "AND recovery_after <= ?", Timestamp.from(leaseUntil), operationId, Timestamp.from(now)) == 1;
    }

    public boolean completeRecovery(String operationId, Instant leaseUntil, Instant retryAt) {
        return jdbc.update("UPDATE payment_credit SET recovery_after = ? WHERE operation_id = ? AND recovery_after = ?",
                Timestamp.from(retryAt), operationId, Timestamp.from(leaseUntil)) == 1;
    }

    private static PaymentCredit map(java.sql.ResultSet rs, int rowNumber) throws java.sql.SQLException {
        String journalId = rs.getString("account_journal_id");
        return new PaymentCredit(rs.getString("operation_id"), UUID.fromString(rs.getString("account_id")),
                rs.getBigDecimal("amount"), PaymentCreditCurrency.valueOf(rs.getString("currency")),
                rs.getString("source_type"), rs.getString("source_ref"), State.valueOf(rs.getString("state")),
                journalId == null ? null : UUID.fromString(journalId), rs.getString("transaction_state"));
    }
}
