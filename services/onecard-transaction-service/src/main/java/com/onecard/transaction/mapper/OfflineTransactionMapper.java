package com.onecard.transaction.mapper;

import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.transaction.dto.OfflineAcceptedDTO;
import com.onecard.transaction.dto.OfflineReviewResultDTO;
import com.onecard.transaction.entity.OfflineTransaction;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class OfflineTransactionMapper {
    private static final String COLUMNS = "operation_id, tenant_id, terminal_id, local_sequence, reservation_id, "
            + "account_id, card_id, amount, currency, token_version, occurred_at, state, risk_reason";
    private final JdbcTemplate jdbc;

    public OfflineTransactionMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(OfflineAcceptedDTO request) {
        insert(request, OfflineTransaction.State.HOLD_PENDING);
    }

    public void insert(OfflineAcceptedDTO request, OfflineTransaction.State state) {
        jdbc.update("INSERT INTO offline_transaction (operation_id, tenant_id, terminal_id, local_sequence, reservation_id, "
                        + "account_id, card_id, amount, currency, token_version, occurred_at, state) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", request.operationId(),
                request.tenantId(), request.terminalId(), request.localSequence(), request.reservationId().toString(),
                request.accountId().toString(), request.cardId().toString(), new BigDecimal(request.amount()),
                request.currency().name(), request.tokenVersion(), request.occurredAt().toString(), state.name());
    }

    public OfflineTransaction find(String operationId) {
        return find(operationId, false);
    }

    public OfflineTransaction find(String operationId, boolean lock) {
        List<OfflineTransaction> rows = jdbc.query("SELECT " + COLUMNS
                        + " FROM offline_transaction WHERE operation_id = ?" + (lock ? " FOR UPDATE" : ""),
                OfflineTransactionMapper::map, operationId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public List<OfflineTransaction> pendingAfter(String operationId, int limit) {
        return jdbc.query("SELECT " + COLUMNS + " FROM offline_transaction WHERE state IN ('HOLD_PENDING', 'RISK_PENDING', 'ONLINE_PENDING') "
                        + "AND operation_id > ? ORDER BY operation_id ASC LIMIT ?", OfflineTransactionMapper::map,
                operationId, limit);
    }

    private static OfflineTransaction map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new OfflineTransaction(
                        rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4), UUID.fromString(rs.getString(5)),
                        UUID.fromString(rs.getString(6)), UUID.fromString(rs.getString(7)), rs.getBigDecimal(8),
                        CurrencyCode.valueOf(rs.getString(9)), rs.getLong(10), Instant.parse(rs.getString(11)),
                        OfflineTransaction.State.valueOf(rs.getString(12)), rs.getString(13));
    }

    public void transition(String operationId, OfflineTransaction.State expected, OfflineTransaction.State next, String reason) {
        jdbc.update("UPDATE offline_transaction SET state = ?, risk_reason = ?, update_time = CURRENT_TIMESTAMP(6) "
                        + "WHERE operation_id = ? AND state = ?", next.name(), reason, operationId, expected.name());
    }

    public OfflineReviewResultDTO findReviewResult(String eventId) {
        return findReviewResult(eventId, false);
    }

    public OfflineReviewResultDTO findReviewResult(String eventId, boolean compensation) {
        String table = compensation ? "offline_compensation_result" : "offline_review_result";
        List<OfflineReviewResultDTO> rows = jdbc.query("SELECT event_id, review_operation_id, offline_operation_id, "
                        + "reservation_id, amount, decision, journal_id FROM " + table + " WHERE event_id = ?",
                (rs, row) -> new OfflineReviewResultDTO(rs.getString(1), rs.getString(2), rs.getString(3),
                        UUID.fromString(rs.getString(4)), rs.getBigDecimal(5),
                        OfflineReviewResultDTO.Decision.valueOf(rs.getString(6)),
                        rs.getString(7) == null ? null : UUID.fromString(rs.getString(7))), eventId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public void insertReviewResult(OfflineReviewResultDTO event) {
        String table = event.decision() == OfflineReviewResultDTO.Decision.COMPENSATED
                ? "offline_compensation_result" : "offline_review_result";
        jdbc.update("INSERT INTO " + table + " (event_id, review_operation_id, offline_operation_id, "
                        + "reservation_id, amount, decision, journal_id) VALUES (?, ?, ?, ?, ?, ?, ?)", event.eventId(),
                event.reviewOperationId(), event.offlineOperationId(), event.reservationId().toString(), event.amount(),
                event.decision().name(), event.journalId() == null ? null : event.journalId().toString());
    }

    public String nextRecovery(Instant now) {
        List<String> rows = jdbc.query("SELECT operation_id FROM offline_transaction WHERE state IN ('HOLD_PENDING', 'RISK_PENDING', 'ONLINE_PENDING') "
                        + "AND (recovery_after IS NULL OR recovery_after <= ?) ORDER BY update_time, operation_id LIMIT 1",
                (rs, row) -> rs.getString(1), Timestamp.from(now));
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public boolean claimRecovery(String operationId, Instant now, Instant leaseUntil) {
        return jdbc.update("UPDATE offline_transaction SET recovery_after = ? WHERE operation_id = ? "
                + "AND state IN ('HOLD_PENDING', 'RISK_PENDING', 'ONLINE_PENDING') AND (recovery_after IS NULL OR recovery_after <= ?)",
                Timestamp.from(leaseUntil), operationId, Timestamp.from(now)) == 1;
    }

    public boolean completeRecovery(String operationId, Instant leaseUntil, Instant retryAt) {
        return jdbc.update("UPDATE offline_transaction SET recovery_after = ? WHERE operation_id = ? AND recovery_after = ?",
                Timestamp.from(retryAt), operationId, Timestamp.from(leaseUntil)) == 1;
    }
}
