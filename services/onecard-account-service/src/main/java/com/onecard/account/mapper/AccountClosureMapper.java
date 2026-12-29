package com.onecard.account.mapper;

import com.onecard.account.entity.AccountClosureJournalEntry;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AccountClosureMapper {
    private final JdbcTemplate jdbc;

    public AccountClosureMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Stream<AccountClosureJournalEntry> journal(UUID accountId) {
        return jdbc.queryForStream("""
                SELECT j.operation_id, j.operation_type, j.original_operation_id, o.source_type, o.source_ref,
                       j.created_at, SUM(l.credit_amount - l.debit_amount) AS balance_change
                FROM account_journal j
                JOIN account_operation o ON o.operation_id = j.operation_id
                JOIN account_journal_line l ON l.journal_id = j.journal_id
                JOIN ledger_account a ON a.ledger_account_id = l.ledger_account_id
                WHERE j.account_id = ? AND a.account_id = j.account_id
                  AND a.account_type IN ('CUSTOMER_AVAILABLE', 'CUSTOMER_RESERVED')
                GROUP BY j.operation_id, j.operation_type, j.original_operation_id, o.source_type, o.source_ref, j.created_at
                HAVING SUM(l.credit_amount - l.debit_amount) <> 0
                ORDER BY j.created_at, j.operation_id
                """, (rs, row) -> new AccountClosureJournalEntry(rs.getString("operation_id"),
                rs.getString("operation_type"), rs.getString("original_operation_id"), rs.getString("source_type"),
                rs.getString("source_ref"), rs.getBigDecimal("balance_change"), rs.getTimestamp("created_at").toInstant()),
                accountId.toString());
    }
}
