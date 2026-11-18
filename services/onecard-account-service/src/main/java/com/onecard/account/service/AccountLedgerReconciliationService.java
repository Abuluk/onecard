package com.onecard.account.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
public class AccountLedgerReconciliationService {

    private final JdbcTemplate jdbc;

    public AccountLedgerReconciliationService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ReconciliationResult reconcile() {
        int accountCount = jdbc.queryForObject("SELECT COUNT(*) FROM account_balance", Integer.class);
        List<AccountMismatch> accountMismatches = jdbc.query(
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
                        UUID.fromString(rs.getString("account_id")),
                        rs.getBigDecimal("book_balance"),
                        rs.getBigDecimal("available_balance"),
                        rs.getBigDecimal("reserved_balance"),
                        rs.getBigDecimal("ledger_available_balance"),
                        rs.getBigDecimal("ledger_reserved_balance")));
        List<UUID> unbalancedJournalIds = jdbc.query(
                "SELECT j.journal_id FROM account_journal j "
                        + "LEFT JOIN account_journal_line l ON l.journal_id = j.journal_id "
                        + "GROUP BY j.journal_id "
                        + "HAVING COUNT(l.line_no) < 2 "
                        + "OR COALESCE(SUM(l.debit_amount), 0.00) <> COALESCE(SUM(l.credit_amount), 0.00) "
                        + "ORDER BY j.journal_id",
                (rs, rowNum) -> UUID.fromString(rs.getString(1)));
        return new ReconciliationResult(accountCount, accountMismatches, unbalancedJournalIds);
    }

    public record ReconciliationResult(int accountCount, List<AccountMismatch> accountMismatches,
            List<UUID> unbalancedJournalIds) {
        public ReconciliationResult {
            accountMismatches = List.copyOf(accountMismatches);
            unbalancedJournalIds = List.copyOf(unbalancedJournalIds);
        }
    }

    public record AccountMismatch(UUID accountId, BigDecimal bookBalance, BigDecimal availableBalance,
            BigDecimal reservedBalance, BigDecimal ledgerAvailableBalance, BigDecimal ledgerReservedBalance) {
    }
}
