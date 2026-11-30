package com.onecard.access.mapper;

import com.onecard.device.api.dto.DeviceEventDTO;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class DeviceEventInboxMapper {

    private final JdbcTemplate jdbc;

    public DeviceEventInboxMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Acceptance accept(DeviceEventDTO event, String eventDigest, String payloadJson, Instant acceptedAt) {
        try {
            jdbc.update("INSERT INTO device_event_inbox (tenant_id, terminal_id, message_id, local_seq_no, "
                            + "event_type, schema_version, payload_digest, event_digest, payload_json, issued_at, "
                            + "occurred_at, accepted_at, "
                            + "create_time, update_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    event.tenantId(), event.terminalId(), event.messageId().toString(), event.localSeqNo(),
                    event.eventType().name(), event.schemaVersion(), event.payloadDigest(), eventDigest, payloadJson,
                    Timestamp.from(event.issuedAt()), Timestamp.from(event.occurredAt()), Timestamp.from(acceptedAt),
                    Timestamp.from(acceptedAt), Timestamp.from(acceptedAt));
            return Acceptance.ACCEPTED;
        } catch (DuplicateKeyException duplicate) {
            StoredEvent existing = findByMessage(event.tenantId(), event.terminalId(), event.messageId());
            if (existing == null) return Acceptance.CONFLICT;
            return existing.eventDigest().equals(eventDigest) ? Acceptance.DUPLICATE : Acceptance.CONFLICT;
        }
    }

    private StoredEvent findByMessage(String tenantId, String terminalId, UUID messageId) {
        List<StoredEvent> rows = jdbc.query("SELECT event_digest FROM device_event_inbox "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND message_id = ?",
                (resultSet, rowNumber) -> new StoredEvent(resultSet.getString("event_digest")),
                tenantId, terminalId, messageId.toString());
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public enum Acceptance {
        ACCEPTED,
        DUPLICATE,
        CONFLICT
    }

    private record StoredEvent(String eventDigest) {
    }
}
