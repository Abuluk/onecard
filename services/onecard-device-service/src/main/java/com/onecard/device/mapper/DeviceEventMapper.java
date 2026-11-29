package com.onecard.device.mapper;

import com.onecard.device.api.dto.DeviceEventType;
import com.onecard.device.entity.StoredDeviceEvent;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class DeviceEventMapper {

    private final JdbcTemplate jdbc;

    public DeviceEventMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public StoredDeviceEvent findByMessage(String tenantId, String terminalId, UUID messageId) {
        return query("SELECT tenant_id, terminal_id, message_id, local_seq_no, schema_version, payload_digest, "
                        + "event_type, issued_at, occurred_at, payload_json, received_at FROM device_inbox "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND message_id = ?",
                tenantId, terminalId, messageId.toString());
    }

    public StoredDeviceEvent findBySequence(String tenantId, String terminalId, long localSeqNo) {
        return query("SELECT tenant_id, terminal_id, message_id, local_seq_no, schema_version, payload_digest, "
                        + "event_type, issued_at, occurred_at, payload_json, received_at FROM device_inbox "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND local_seq_no = ?",
                tenantId, terminalId, localSeqNo);
    }

    public void insert(StoredDeviceEvent event) {
        jdbc.update("INSERT INTO device_inbox (tenant_id, terminal_id, message_id, local_seq_no, schema_version, "
                        + "payload_digest, event_type, issued_at, occurred_at, payload_json, receipt_status, "
                        + "received_at, create_time, update_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'RECEIVED', ?, ?, ?)",
                event.tenantId(), event.terminalId(), event.messageId().toString(), event.localSeqNo(),
                event.schemaVersion(), event.payloadDigest(), event.eventType().name(),
                Timestamp.from(event.issuedAt()), Timestamp.from(event.occurredAt()), event.payloadJson(),
                Timestamp.from(event.receivedAt()), Timestamp.from(event.receivedAt()), Timestamp.from(event.receivedAt()));
    }

    public void ensureSequence(String tenantId, String terminalId, Instant now) {
        try {
            jdbc.update("INSERT INTO device_event_sequence (tenant_id, terminal_id, next_expected_local_seq_no, "
                            + "create_time, update_time) VALUES (?, ?, 1, ?, ?)",
                    tenantId, terminalId, Timestamp.from(now), Timestamp.from(now));
        } catch (DuplicateKeyException ignored) {
            // A concurrent first event created the cursor. The locking read below observes it.
        }
    }

    public long findNextExpectedForUpdate(String tenantId, String terminalId) {
        Long next = jdbc.queryForObject("SELECT next_expected_local_seq_no FROM device_event_sequence "
                        + "WHERE tenant_id = ? AND terminal_id = ? FOR UPDATE", Long.class, tenantId, terminalId);
        if (next == null) throw new IllegalStateException("Device event sequence cursor is missing");
        return next;
    }

    public void advanceNextExpected(String tenantId, String terminalId, long nextExpected, Instant now) {
        jdbc.update("UPDATE device_event_sequence SET next_expected_local_seq_no = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND terminal_id = ?",
                nextExpected, Timestamp.from(now), tenantId, terminalId);
    }

    public boolean currentCertificateMatches(String tenantId, String terminalId, String fingerprint, Instant now) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM device_registry r "
                        + "JOIN device_certificate c ON c.tenant_id = r.tenant_id AND c.terminal_id = r.terminal_id "
                        + "WHERE r.tenant_id = ? AND r.terminal_id = ? AND r.status = 'ACTIVE' "
                        + "AND c.certificate_fingerprint = ? AND c.certificate_not_after > ? "
                        + "AND ((c.lifecycle_status = 'CURRENT' AND r.certificate_fingerprint = c.certificate_fingerprint) "
                        + "OR (c.lifecycle_status = 'REPLACED' AND c.overlap_until > ?))",
                Integer.class, tenantId, terminalId, fingerprint, Timestamp.from(now), Timestamp.from(now));
        return count != null && count == 1;
    }

    private StoredDeviceEvent query(String sql, Object... parameters) {
        List<StoredDeviceEvent> events = jdbc.query(sql, (resultSet, rowNumber) -> new StoredDeviceEvent(
                resultSet.getString("tenant_id"), resultSet.getString("terminal_id"),
                UUID.fromString(resultSet.getString("message_id")), resultSet.getLong("local_seq_no"),
                resultSet.getInt("schema_version"), resultSet.getString("payload_digest"),
                DeviceEventType.valueOf(resultSet.getString("event_type")),
                resultSet.getTimestamp("issued_at").toInstant(), resultSet.getTimestamp("occurred_at").toInstant(),
                resultSet.getString("payload_json"), resultSet.getTimestamp("received_at").toInstant()), parameters);
        return events.isEmpty() ? null : events.getFirst();
    }
}
