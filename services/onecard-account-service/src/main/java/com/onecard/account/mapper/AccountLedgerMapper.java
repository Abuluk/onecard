package com.onecard.account.mapper;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

public class AccountLedgerMapper {
    private final JdbcTemplate jdbc;

    public AccountLedgerMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void createCustomerAccounts(UUID accountId) {
        jdbc.update("INSERT INTO ledger_account (ledger_account_id, account_type, account_id, currency) "
                        + "VALUES (?, 'CUSTOMER_AVAILABLE', ?, 'CNY')",
                UUID.randomUUID().toString(), accountId.toString());
        jdbc.update("INSERT INTO ledger_account (ledger_account_id, account_type, account_id, currency) "
                        + "VALUES (?, 'CUSTOMER_RESERVED', ?, 'CNY')",
                UUID.randomUUID().toString(), accountId.toString());
    }

    public String findCustomerLedger(UUID accountId, String type) {
        return jdbc.query("SELECT ledger_account_id FROM ledger_account WHERE account_id = ? AND account_type = ?",
                (rs, rowNum) -> rs.getString(1), accountId.toString(), type).stream().findFirst().orElse(null);
    }

    public void postJournal(UUID journalId, String operationId, UUID accountId, String type,
            String originalOperationId, BigDecimal amount, String debitLedger, String creditLedger) {
        jdbc.update("INSERT INTO account_journal (journal_id, operation_id, account_id, operation_type, "
                        + "original_operation_id, amount, currency) VALUES (?, ?, ?, ?, ?, ?, 'CNY')",
                journalId.toString(), operationId, accountId.toString(), type, originalOperationId, amount);
        jdbc.update("INSERT INTO account_journal_line (journal_id, line_no, ledger_account_id, debit_amount, credit_amount) "
                        + "VALUES (?, 1, ?, ?, ?), (?, 2, ?, ?, ?)",
                journalId.toString(), debitLedger, amount, BigDecimal.ZERO,
                journalId.toString(), creditLedger, BigDecimal.ZERO, amount);
    }

    public void audit(String operationId, String actor, String action, String entityType, UUID entityId,
            String reason, String outcome, String traceId) {
        jdbc.update("INSERT INTO account_audit (audit_id, operation_id, actor_service, action, entity_type, "
                        + "entity_id, reason, outcome, trace_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID().toString(), operationId, actor, action, entityType, entityId.toString(), reason,
                outcome, traceId);
    }

    public void enqueue(String operationId, String eventType, String aggregateType, String aggregateId, String payload) {
        jdbc.update("INSERT INTO account_outbox (event_id, operation_id, event_type, schema_version, "
                        + "aggregate_type, aggregate_id, payload) VALUES (?, ?, ?, 1, ?, ?, ?)",
                UUID.randomUUID().toString(), operationId, eventType, aggregateType, aggregateId, payload);
    }
}
