package com.onecard.account.mapper;

import java.math.BigDecimal;
import org.springframework.jdbc.core.JdbcTemplate;

public class AccountOperationMapper {
    private final JdbcTemplate jdbc;

    public AccountOperationMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public ExistingOperation find(String operationId) {
        return jdbc.query("SELECT operation_type, request_hash, result_payload FROM account_operation "
                        + "WHERE operation_id = ?",
                (rs, rowNum) -> new ExistingOperation(rs.getString("operation_type"),
                        rs.getString("request_hash"), rs.getString("result_payload")),
                operationId).stream().findFirst().orElse(null);
    }

    public void begin(String operationId, String type, String digest, String accountId) {
        jdbc.update("INSERT INTO account_operation (operation_id, operation_type, request_hash, account_id, "
                        + "status, result_payload) VALUES (?, ?, ?, ?, 'PROCESSING', '{}')",
                operationId, type, digest, accountId);
    }

    public void complete(String operationId, String status, String payload, String accountId,
            BigDecimal amount, String journalId) {
        jdbc.update("UPDATE account_operation SET status = ?, result_payload = ?, account_id = ?, "
                        + "amount = COALESCE(?, amount), journal_id = COALESCE(?, journal_id) "
                        + "WHERE operation_id = ?",
                status, payload, accountId, amount, journalId, operationId);
    }

    public record ExistingOperation(String operationType, String requestHash, String resultPayload) {
    }
}
