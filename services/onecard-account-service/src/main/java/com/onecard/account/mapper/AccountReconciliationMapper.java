package com.onecard.account.mapper;

import com.onecard.account.api.dto.AccountJournalLineVO;
import com.onecard.account.api.dto.AccountJournalSnapshotQuery;
import com.onecard.account.api.dto.AccountJournalSnapshotVO;
import com.onecard.account.api.dto.AccountOperationType;
import com.onecard.account.api.dto.OperationStatus;
import com.onecard.account.api.dto.CurrencyCode;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AccountReconciliationMapper {
    private final JdbcTemplate jdbc;

    public AccountReconciliationMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public int accountCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM account_balance", Integer.class);
    }

    public List<AccountMismatch> accountMismatches() {
        return jdbc.query(
                "SELECT account_id, book_balance, available_balance, reserved_balance, "
                        + "ledger_available_balance, ledger_reserved_balance FROM ("
                        + "SELECT b.account_id, b.book_balance, b.available_balance, b.reserved_balance, "
                        + "COALESCE(SUM(CASE WHEN la.account_type = 'CUSTOMER_AVAILABLE' "
                        + "THEN jl.credit_amount - jl.debit_amount ELSE 0.00 END), 0.00) "
                        + "AS ledger_available_balance, "
                        + "COALESCE(SUM(CASE WHEN la.account_type = 'CUSTOMER_RESERVED' "
                        + "THEN jl.credit_amount - jl.debit_amount ELSE 0.00 END), 0.00) "
                        + "AS ledger_reserved_balance "
                        + "FROM account_balance b "
                        + "LEFT JOIN ledger_account la ON la.account_id = b.account_id "
                        + "AND la.account_type IN ('CUSTOMER_AVAILABLE', 'CUSTOMER_RESERVED') "
                        + "LEFT JOIN account_journal_line jl ON jl.ledger_account_id = la.ledger_account_id "
                        + "GROUP BY b.account_id, b.book_balance, b.available_balance, b.reserved_balance"
                        + ") balances WHERE book_balance <> available_balance + reserved_balance "
                        + "OR available_balance <> ledger_available_balance "
                        + "OR reserved_balance <> ledger_reserved_balance ORDER BY account_id",
                (rs, rowNum) -> new AccountMismatch(
                        UUID.fromString(rs.getString("account_id")), rs.getBigDecimal("book_balance"),
                        rs.getBigDecimal("available_balance"), rs.getBigDecimal("reserved_balance"),
                        rs.getBigDecimal("ledger_available_balance"), rs.getBigDecimal("ledger_reserved_balance")));
    }

    public List<UUID> unbalancedJournalIds() {
        return jdbc.query(
                "SELECT j.journal_id FROM account_journal j "
                        + "LEFT JOIN account_journal_line l ON l.journal_id = j.journal_id "
                        + "GROUP BY j.journal_id "
                        + "HAVING COUNT(l.line_no) < 2 "
                        + "OR COALESCE(SUM(l.debit_amount), 0.00) <> COALESCE(SUM(l.credit_amount), 0.00) "
                        + "ORDER BY j.journal_id",
                (rs, rowNum) -> UUID.fromString(rs.getString(1)));
    }

    public JournalSnapshotRead journalSnapshots(AccountJournalSnapshotQuery query, int fetchSize) {
        Instant snapshotAt = query.snapshotAt() == null
                ? jdbc.queryForObject("SELECT CURRENT_TIMESTAMP(6)", Timestamp.class).toInstant()
                : query.snapshotAt();
        String cursorClause = query.afterCreatedAt() == null ? ""
                : "AND (j.created_at > ? OR (j.created_at = ? AND j.journal_id > ?)) ";
        String sql = "SELECT j.journal_id, j.operation_id, j.account_id, j.operation_type, o.status, "
                + "j.original_operation_id, o.source_type, o.source_ref, j.amount, j.currency, j.created_at "
                + "FROM account_journal j JOIN account_operation o ON o.operation_id = j.operation_id "
                + "WHERE j.created_at >= ? AND j.created_at < ? AND j.created_at <= ? " + cursorClause
                + "ORDER BY j.created_at, j.journal_id LIMIT ?";
        List<Object> parameters = new ArrayList<>();
        parameters.add(Timestamp.from(query.from()));
        parameters.add(Timestamp.from(query.to()));
        parameters.add(Timestamp.from(snapshotAt));
        if (query.afterCreatedAt() != null) {
            parameters.add(Timestamp.from(query.afterCreatedAt()));
            parameters.add(Timestamp.from(query.afterCreatedAt()));
            parameters.add(query.afterJournalId().toString());
        }
        parameters.add(fetchSize);

        List<JournalHeader> headers = jdbc.query(sql, (rs, rowNum) -> new JournalHeader(
                UUID.fromString(rs.getString("journal_id")), rs.getString("operation_id"),
                UUID.fromString(rs.getString("account_id")),
                AccountOperationType.valueOf(rs.getString("operation_type")),
                OperationStatus.valueOf(rs.getString("status")),
                rs.getString("original_operation_id"), rs.getString("source_type"), rs.getString("source_ref"),
                rs.getBigDecimal("amount"), CurrencyCode.valueOf(rs.getString("currency")),
                rs.getTimestamp("created_at").toInstant()), parameters.toArray());
        if (headers.isEmpty()) return new JournalSnapshotRead(snapshotAt, List.of());

        List<Object> journalIds = headers.stream().map(header -> header.journalId().toString())
                .map(value -> (Object) value).toList();
        String placeholders = String.join(", ", java.util.Collections.nCopies(journalIds.size(), "?"));
        String linesSql = "SELECT l.journal_id, l.line_no, a.account_type, a.control_key, a.currency, "
                + "l.debit_amount, l.credit_amount FROM account_journal_line l "
                + "JOIN ledger_account a ON a.ledger_account_id = l.ledger_account_id "
                + "WHERE l.journal_id IN (" + placeholders + ") ORDER BY l.journal_id, l.line_no";
        Map<UUID, List<AccountJournalLineVO>> linesByJournal = new HashMap<>();
        headers.forEach(header -> linesByJournal.put(header.journalId(), new ArrayList<>()));
        jdbc.query(linesSql, rs -> {
            UUID journalId = UUID.fromString(rs.getString("journal_id"));
            linesByJournal.get(journalId).add(new AccountJournalLineVO(rs.getShort("line_no"),
                    rs.getString("account_type"), rs.getString("control_key"),
                    CurrencyCode.valueOf(rs.getString("currency")), rs.getBigDecimal("debit_amount"),
                    rs.getBigDecimal("credit_amount")));
        }, journalIds.toArray());

        List<AccountJournalSnapshotVO> snapshots = headers.stream().map(header -> new AccountJournalSnapshotVO(
                header.operationId(), header.accountId(),
                header.operationType(), header.status(), header.originalOperationId(), header.sourceType(), header.sourceRef(),
                header.journalId(), header.amount(), header.currency(), header.createdAt(),
                linesByJournal.get(header.journalId()))).toList();
        return new JournalSnapshotRead(snapshotAt, snapshots);
    }

    private record JournalHeader(UUID journalId, String operationId, UUID accountId,
            AccountOperationType operationType, OperationStatus status, String originalOperationId,
            String sourceType, String sourceRef,
            BigDecimal amount, CurrencyCode currency, java.time.Instant createdAt) {
    }

    public record JournalSnapshotRead(Instant snapshotAt, List<AccountJournalSnapshotVO> snapshots) {
        public JournalSnapshotRead {
            snapshots = List.copyOf(snapshots);
        }
    }

    public record AccountMismatch(UUID accountId, BigDecimal bookBalance, BigDecimal availableBalance,
            BigDecimal reservedBalance, BigDecimal ledgerAvailableBalance, BigDecimal ledgerReservedBalance) {
    }
}
