package com.onecard.clearing.mapper;

import com.onecard.clearing.service.TransactionAccountReconciliationMatcher.Difference;
import com.onecard.transaction.api.dto.TransactionReconciliationType;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ReconciliationSourceDifferenceMapper {
    private final JdbcTemplate jdbc;

    public ReconciliationSourceDifferenceMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insertAll(UUID importId, List<Difference> differences, Instant createdAt) {
        jdbc.batchUpdate("INSERT INTO reconciliation_source_difference (difference_id, import_id, difference_code, "
                        + "operation_id, record_type, account_id, transaction_journal_id, account_journal_id, "
                        + "transaction_amount, account_amount, currency, tenant_id, terminal_id, local_sequence, "
                        + "message_id, create_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                differences, 250, (PreparedStatement statement, Difference difference) -> {
                    statement.setString(1, UUID.randomUUID().toString());
                    statement.setString(2, importId.toString());
                    statement.setString(3, difference.differenceCode());
                    statement.setString(4, difference.operationId());
                    statement.setString(5, difference.recordType().name());
                    statement.setString(6, difference.accountId().toString());
                    setUuid(statement, 7, difference.transactionJournalId());
                    setUuid(statement, 8, difference.accountJournalId());
                    statement.setBigDecimal(9, difference.transactionAmount());
                    statement.setBigDecimal(10, difference.accountAmount());
                    statement.setString(11, difference.currency());
                    statement.setString(12, difference.tenantId());
                    statement.setString(13, difference.terminalId());
                    if (difference.localSequence() == null) statement.setNull(14, java.sql.Types.BIGINT);
                    else statement.setLong(14, difference.localSequence());
                    setUuid(statement, 15, difference.messageId());
                    statement.setTimestamp(16, Timestamp.from(createdAt));
                });
    }

    public List<Difference> findByImport(UUID importId) {
        return jdbc.query("SELECT operation_id, record_type, account_id, transaction_journal_id, account_journal_id, "
                        + "transaction_amount, account_amount, currency, difference_code, tenant_id, terminal_id, "
                        + "local_sequence, message_id FROM reconciliation_source_difference "
                        + "WHERE import_id = ? ORDER BY operation_id, record_type, difference_code",
                (rs, row) -> new Difference(rs.getString("operation_id"),
                        TransactionReconciliationType.valueOf(rs.getString("record_type")),
                        UUID.fromString(rs.getString("account_id")), uuid(rs.getString("transaction_journal_id")),
                        uuid(rs.getString("account_journal_id")), rs.getBigDecimal("transaction_amount"),
                        rs.getBigDecimal("account_amount"), rs.getString("currency"),
                        rs.getString("difference_code"), rs.getString("tenant_id"), rs.getString("terminal_id"),
                        number(rs.getObject("local_sequence")), uuid(rs.getString("message_id"))), importId.toString());
    }

    private static void setUuid(PreparedStatement statement, int index, UUID value) throws java.sql.SQLException {
        if (value == null) statement.setNull(index, java.sql.Types.CHAR);
        else statement.setString(index, value.toString());
    }

    private static UUID uuid(String value) {
        return value == null ? null : UUID.fromString(value);
    }

    private static Long number(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }
}
