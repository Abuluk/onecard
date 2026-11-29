package com.onecard.transaction.mapper;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public class DeviceConsumptionInboxMapper {

    private final JdbcTemplate jdbc;

    public DeviceConsumptionInboxMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Claim claim(String messageId, String tenantId, String terminalId, long localSeqNo, String payloadDigest,
            String operationId, Instant now) {
        try {
            jdbc.update("INSERT INTO device_consumption_inbox (message_id, tenant_id, terminal_id, local_seq_no, "
                            + "payload_digest, operation_id, create_time, update_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    messageId, tenantId, terminalId, localSeqNo, payloadDigest, operationId,
                    java.sql.Timestamp.from(now), java.sql.Timestamp.from(now));
            return Claim.NEW;
        } catch (DuplicateKeyException duplicate) {
            Row existing = find(messageId);
            if (existing == null) return Claim.CONFLICT;
            if (!existing.payloadDigest().equals(payloadDigest)) return Claim.CONFLICT;
            if ("PROCESSED".equals(existing.status())) return Claim.DUPLICATE;
            jdbc.update("UPDATE device_consumption_inbox SET attempts = attempts + 1, update_time = ? "
                            + "WHERE message_id = ? AND processing_status = 'RECEIVED'",
                    java.sql.Timestamp.from(now), messageId);
            return Claim.NEW;
        }
    }

    public void processed(String messageId, Instant now) {
        jdbc.update("UPDATE device_consumption_inbox SET processing_status = 'PROCESSED', last_error = NULL, "
                        + "update_time = ? WHERE message_id = ?", java.sql.Timestamp.from(now), messageId);
    }

    public void failed(String messageId, String error, Instant now) {
        jdbc.update("UPDATE device_consumption_inbox SET last_error = ?, update_time = ? WHERE message_id = ?",
                error, java.sql.Timestamp.from(now), messageId);
    }

    private Row find(String messageId) {
        List<Row> rows = jdbc.query("SELECT payload_digest, processing_status FROM device_consumption_inbox "
                        + "WHERE message_id = ?", (resultSet, rowNumber) -> new Row(
                        resultSet.getString("payload_digest"), resultSet.getString("processing_status")), messageId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public enum Claim {
        NEW,
        DUPLICATE,
        CONFLICT
    }

    private record Row(String payloadDigest, String status) {
    }
}
