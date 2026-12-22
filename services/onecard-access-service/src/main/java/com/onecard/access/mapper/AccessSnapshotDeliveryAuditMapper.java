package com.onecard.access.mapper;

import com.onecard.access.entity.AccessSnapshotDeliveryAuditEvent;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class AccessSnapshotDeliveryAuditMapper {

    private final JdbcTemplate jdbc;

    public AccessSnapshotDeliveryAuditMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public AuditHead lockHead(String tenantId, String doorId, Instant changedAt) {
        boolean postgres = jdbc.execute((ConnectionCallback<Boolean>) connection -> {
            String productName = connection.getMetaData().getDatabaseProductName().toLowerCase();
            return productName.contains("postgres") || productName.contains("opengauss");
        });
        if (postgres) {
            jdbc.update("MERGE INTO access_snapshot_delivery_audit_head target "
                            + "USING (VALUES (?, ?, ?)) source(tenant_id, door_id, changed_at) "
                            + "ON target.tenant_id = source.tenant_id AND target.door_id = source.door_id "
                            + "WHEN NOT MATCHED THEN INSERT (tenant_id, door_id, last_sequence, last_event_hash, "
                            + "create_time, update_time) VALUES (source.tenant_id, source.door_id, 0, NULL, "
                            + "source.changed_at, source.changed_at)", tenantId, doorId, Timestamp.from(changedAt));
        } else {
            jdbc.update("INSERT INTO access_snapshot_delivery_audit_head (tenant_id, door_id, last_sequence, "
                            + "last_event_hash, create_time, update_time) VALUES (?, ?, 0, NULL, ?, ?) "
                            + "ON DUPLICATE KEY UPDATE tenant_id = VALUES(tenant_id)",
                    tenantId, doorId, Timestamp.from(changedAt), Timestamp.from(changedAt));
        }
        return jdbc.queryForObject("SELECT last_sequence, last_event_hash FROM access_snapshot_delivery_audit_head "
                        + "WHERE tenant_id = ? AND door_id = ? FOR UPDATE",
                (resultSet, rowNumber) -> new AuditHead(resultSet.getLong("last_sequence"),
                        resultSet.getString("last_event_hash")), tenantId, doorId);
    }

    public void append(AccessSnapshotDeliveryAuditEvent event, Instant changedAt) {
        jdbc.update("INSERT INTO access_snapshot_delivery_audit (event_id, tenant_id, door_id, delivery_id, "
                        + "event_sequence, event_source, actor_ref, event_type, occurred_at, payload_hash, "
                        + "event_payload_json, previous_hash, event_hash, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                event.eventId().toString(), event.tenantId(), event.doorId(), event.deliveryId().toString(),
                event.sequence(), event.eventSource(), event.actorRef(), event.eventType(),
                Timestamp.from(event.occurredAt()), event.payloadHash(), event.payloadJson(), event.previousHash(),
                event.eventHash(),
                Timestamp.from(changedAt), Timestamp.from(changedAt));
        int updated = jdbc.update("UPDATE access_snapshot_delivery_audit_head SET last_sequence = ?, "
                        + "last_event_hash = ?, update_time = ? WHERE tenant_id = ? AND door_id = ? "
                        + "AND last_sequence = ?",
                event.sequence(), event.eventHash(), Timestamp.from(changedAt), event.tenantId(), event.doorId(),
                event.sequence() - 1);
        if (updated != 1) throw new IllegalStateException("Snapshot delivery audit head changed unexpectedly");
    }

    public List<AccessSnapshotDeliveryAuditEvent> findForVerification(String tenantId, String doorId) {
        return jdbc.query("SELECT event_id, tenant_id, door_id, delivery_id, event_sequence, event_source, "
                        + "actor_ref, event_type, occurred_at, event_payload_json, payload_hash, previous_hash, "
                        + "event_hash "
                        + "FROM access_snapshot_delivery_audit WHERE tenant_id = ? AND door_id = ? "
                        + "ORDER BY event_sequence",
                (resultSet, rowNumber) -> new AccessSnapshotDeliveryAuditEvent(
                        UUID.fromString(resultSet.getString("event_id")), resultSet.getString("tenant_id"),
                        resultSet.getString("door_id"), UUID.fromString(resultSet.getString("delivery_id")),
                        resultSet.getLong("event_sequence"), resultSet.getString("event_source"),
                        resultSet.getString("actor_ref"), resultSet.getString("event_type"),
                        resultSet.getTimestamp("occurred_at").toInstant(), resultSet.getString("event_payload_json"),
                        resultSet.getString("payload_hash"), resultSet.getString("previous_hash"),
                        resultSet.getString("event_hash")),
                tenantId, doorId);
    }

    public record AuditHead(long sequence, String hash) {
    }
}
