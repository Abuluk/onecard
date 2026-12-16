package com.onecard.transaction.mapper;

import com.onecard.transaction.api.dto.TransactionReconciliationQuery;
import com.onecard.transaction.api.dto.TransactionReconciliationSnapshotVO;
import com.onecard.transaction.api.dto.TransactionReconciliationType;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class TransactionReconciliationMapper {
    private final JdbcTemplate jdbc;

    public TransactionReconciliationMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public TransactionSnapshotRead findSnapshots(TransactionReconciliationQuery query, int fetchSize) {
        Instant snapshotAt = query.snapshotAt() == null
                ? jdbc.queryForObject("SELECT CURRENT_TIMESTAMP(6)", Timestamp.class).toInstant()
                : query.snapshotAt();
        String cursorClause = query.afterCreatedAt() == null ? ""
                : "AND (source.created_at > ? OR (source.created_at = ? AND "
                        + "(source.operation_id > ? OR (source.operation_id = ? AND source.record_type > ?)))) ";
        String sql = "SELECT source.record_type, source.operation_id, source.account_id, source.card_id, "
                + "source.amount, source.currency, source.source_type, source.source_ref, source.state, "
                + "source.journal_id, source.occurred_at_instant, source.occurred_at_text, source.created_at, "
                + "source.tenant_id, source.terminal_id, "
                + "source.local_sequence, source.reservation_id, source.message_id FROM ("
                + "SELECT 'DEBIT' AS record_type, operation_id, account_id, card_id, amount, currency, source_type, "
                + "source_ref, state, journal_id, occurred_at AS occurred_at_instant, "
                + "CAST(NULL AS CHAR(40)) AS occurred_at_text, create_time AS created_at, "
                + "CAST(NULL AS CHAR(64)) AS tenant_id, CAST(NULL AS CHAR(64)) AS terminal_id, "
                + "CAST(NULL AS BIGINT) AS local_sequence, CAST(NULL AS CHAR(36)) AS reservation_id, "
                + "CAST(NULL AS CHAR(36)) AS message_id FROM transaction_debit "
                + "UNION ALL SELECT 'CREDIT', operation_id, account_id, CAST(NULL AS CHAR(36)), amount, currency, "
                + "source_type, source_ref, state, journal_id, CAST(NULL AS DATETIME), "
                + "CAST(NULL AS CHAR(40)), create_time, "
                + "CAST(NULL AS CHAR(64)), CAST(NULL AS CHAR(64)), CAST(NULL AS BIGINT), "
                + "CAST(NULL AS CHAR(36)), CAST(NULL AS CHAR(36)) FROM transaction_credit "
                + "UNION ALL SELECT 'OFFLINE_CONSUMPTION', offline.operation_id, offline.account_id, offline.card_id, "
                + "offline.amount, offline.currency, 'DEVICE_CONSUMPTION', "
                + "CAST(NULL AS CHAR(128)), offline.state, "
                + "COALESCE(compensation.journal_id, review.journal_id) AS journal_id, "
                + "CAST(NULL AS DATETIME) AS occurred_at_instant, offline.occurred_at AS occurred_at_text, "
                + "offline.create_time, offline.tenant_id, offline.terminal_id, "
                + "offline.local_sequence, offline.reservation_id, inbox.message_id "
                + "FROM offline_transaction offline LEFT JOIN device_consumption_inbox inbox "
                + "ON inbox.operation_id = offline.operation_id LEFT JOIN offline_review_result review "
                + "ON review.offline_operation_id = offline.operation_id "
                + "LEFT JOIN offline_compensation_result compensation "
                + "ON compensation.offline_operation_id = offline.operation_id) source "
                + "WHERE source.created_at >= ? AND source.created_at < ? AND source.created_at <= ? " + cursorClause
                + "ORDER BY source.created_at, source.operation_id, source.record_type LIMIT ?";

        List<Object> parameters = new ArrayList<>();
        parameters.add(Timestamp.from(query.from()));
        parameters.add(Timestamp.from(query.to()));
        parameters.add(Timestamp.from(snapshotAt));
        if (query.afterCreatedAt() != null) {
            parameters.add(Timestamp.from(query.afterCreatedAt()));
            parameters.add(Timestamp.from(query.afterCreatedAt()));
            parameters.add(query.afterOperationId());
            parameters.add(query.afterOperationId());
            parameters.add(query.afterRecordType().name());
        }
        parameters.add(fetchSize);

        List<TransactionReconciliationSnapshotVO> snapshots = jdbc.query(sql, (rs, row) -> {
            TransactionReconciliationType recordType = TransactionReconciliationType.valueOf(rs.getString("record_type"));
            String operationId = rs.getString("operation_id");
            return new TransactionReconciliationSnapshotVO(
                recordType, operationId,
                UUID.fromString(rs.getString("account_id")), uuid(rs.getString("card_id")),
                rs.getBigDecimal("amount"), com.onecard.transaction.api.dto.TransactionCurrencyCode.valueOf(rs.getString("currency")),
                rs.getString("source_type"), rs.getString("source_ref"), rs.getString("state"),
                uuid(rs.getString("journal_id")), occurredAt(rs.getTimestamp("occurred_at_instant"),
                        rs.getString("occurred_at_text")),
                rs.getTimestamp("created_at").toInstant(), rs.getString("tenant_id"), rs.getString("terminal_id"),
                number(rs.getObject("local_sequence")), uuid(rs.getString("reservation_id")),
                uuid(rs.getString("message_id")), reservationReleaseOperationId(recordType, operationId));
        }, parameters.toArray());
        return new TransactionSnapshotRead(snapshotAt, snapshots);
    }

    private static String reservationReleaseOperationId(TransactionReconciliationType recordType, String operationId) {
        if (recordType != TransactionReconciliationType.OFFLINE_CONSUMPTION) return null;
        String identity = java.util.UUID.nameUUIDFromBytes(operationId.getBytes(java.nio.charset.StandardCharsets.UTF_8))
                .toString();
        return "offline-reconcile:" + identity;
    }

    private static UUID uuid(String value) {
        return value == null ? null : UUID.fromString(value);
    }

    private static Long number(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    private static java.time.Instant occurredAt(Timestamp timestamp, String text) {
        if (timestamp != null) return timestamp.toInstant();
        return text == null ? null : java.time.Instant.parse(text);
    }

    public record TransactionSnapshotRead(Instant snapshotAt,
            List<TransactionReconciliationSnapshotVO> snapshots) {
        public TransactionSnapshotRead {
            snapshots = List.copyOf(snapshots);
        }
    }
}
