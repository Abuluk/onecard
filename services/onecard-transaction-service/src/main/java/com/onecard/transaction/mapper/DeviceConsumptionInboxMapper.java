package com.onecard.transaction.mapper;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Repository
public class DeviceConsumptionInboxMapper {

    private final JdbcTemplate jdbc;

    public DeviceConsumptionInboxMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Claim claim(String messageId, String tenantId, String terminalId, long localSeqNo, String payloadDigest,
            String operationId, Instant now) {
        return claim(messageId, tenantId, terminalId, localSeqNo, payloadDigest, operationId, "ONLINE", now);
    }

    public Claim claim(String messageId, String tenantId, String terminalId, long localSeqNo, String payloadDigest,
            String operationId, String mode, Instant now) {
        Instant leaseUntil = now.plus(120, ChronoUnit.SECONDS);
        try {
            jdbc.update("INSERT INTO device_consumption_inbox (message_id, tenant_id, terminal_id, local_seq_no, "
                            + "payload_digest, operation_id, processing_mode, processing_lease_until, create_time, "
                            + "update_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    messageId, tenantId, terminalId, localSeqNo, payloadDigest, operationId, mode,
                    Timestamp.from(leaseUntil), Timestamp.from(now), Timestamp.from(now));
            return Claim.NEW;
        } catch (DuplicateKeyException duplicate) {
            Row existing = find(messageId);
            if (existing == null || !existing.tenantId().equals(tenantId) || !existing.terminalId().equals(terminalId)
                    || existing.localSeqNo() != localSeqNo || !existing.operationId().equals(operationId)
                    || !existing.payloadDigest().equals(payloadDigest)) return Claim.CONFLICT;
            if ("PROCESSED".equals(existing.status())) {
                if (existing.mode().equals(mode)) return Claim.DUPLICATE;
                if (!"ONLINE".equals(existing.mode()) || !"OFFLINE".equals(mode)) return Claim.CONFLICT;
                return acquire(messageId, existing, mode, now, leaseUntil);
            }
            if (existing.leaseUntil() != null && existing.leaseUntil().isAfter(now)) return Claim.BUSY;
            if (!existing.mode().equals(mode)
                    && !("ONLINE".equals(existing.mode()) && "OFFLINE".equals(mode))) return Claim.CONFLICT;
            return acquire(messageId, existing, mode, now, leaseUntil);
        }
    }

    private Claim acquire(String messageId, Row existing, String mode, Instant now, Instant leaseUntil) {
        Timestamp previousLease = existing.leaseUntil() == null ? null : Timestamp.from(existing.leaseUntil());
        int updated = jdbc.update("UPDATE device_consumption_inbox SET processing_status = 'RECEIVED', "
                        + "processing_mode = ?, processing_lease_until = ?, attempts = attempts + 1, "
                        + "update_time = ? WHERE message_id = ? AND processing_status = ? "
                        + "AND processing_mode = ? AND ((processing_lease_until IS NULL AND ? IS NULL) "
                        + "OR processing_lease_until = ?)",
                mode, Timestamp.from(leaseUntil), Timestamp.from(now), messageId, existing.status(), existing.mode(),
                previousLease, previousLease);
        return updated == 1 ? Claim.NEW : Claim.BUSY;
    }

    public void processed(String messageId, Instant now) {
        jdbc.update("UPDATE device_consumption_inbox SET processing_status = 'PROCESSED', last_error = NULL, "
                        + "processing_lease_until = NULL, update_time = ? WHERE message_id = ?",
                Timestamp.from(now), messageId);
    }

    public void failed(String messageId, String error, Instant now) {
        jdbc.update("UPDATE device_consumption_inbox SET processing_status = 'RECEIVED', last_error = ?, "
                        + "processing_lease_until = NULL, update_time = ? WHERE message_id = ?",
                error, Timestamp.from(now), messageId);
    }

    private Row find(String messageId) {
        List<Row> rows = jdbc.query("SELECT tenant_id, terminal_id, local_seq_no, payload_digest, operation_id, "
                        + "processing_status, processing_mode, processing_lease_until "
                        + "FROM device_consumption_inbox WHERE message_id = ?",
                (resultSet, rowNumber) -> {
                    Timestamp leaseUntil = resultSet.getTimestamp("processing_lease_until");
                    return new Row(resultSet.getString("tenant_id"), resultSet.getString("terminal_id"),
                            resultSet.getLong("local_seq_no"), resultSet.getString("payload_digest"),
                            resultSet.getString("operation_id"), resultSet.getString("processing_status"),
                            resultSet.getString("processing_mode"),
                            leaseUntil == null ? null : leaseUntil.toInstant());
                }, messageId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public enum Claim {
        NEW,
        DUPLICATE,
        BUSY,
        CONFLICT
    }

    private record Row(String tenantId, String terminalId, long localSeqNo, String payloadDigest,
            String operationId, String status, String mode, Instant leaseUntil) {
    }
}
