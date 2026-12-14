package com.onecard.notification.mapper;

import com.onecard.notification.api.dto.NotificationEventDTO;
import com.onecard.notification.entity.NotificationAggregateCheckpoint;
import com.onecard.notification.entity.NotificationInboxRecord;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class NotificationEventInboxMapper {
    private final JdbcTemplate jdbc;

    public NotificationEventInboxMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public NotificationInboxRecord find(String eventId) {
        return jdbc.query("SELECT event_id, payload_digest, event_type, tenant_id, aggregate_type, aggregate_id, "
                        + "aggregate_version, template_code, channels, processing_status "
                        + "FROM notification_event_inbox WHERE event_id = ?",
                (rs, rowNum) -> new NotificationInboxRecord(rs.getString("event_id"),
                        rs.getString("payload_digest"), rs.getString("event_type"), rs.getString("tenant_id"),
                        rs.getString("aggregate_type"), rs.getString("aggregate_id"), rs.getLong("aggregate_version"),
                        rs.getString("template_code"), rs.getString("channels"), rs.getString("processing_status")),
                eventId).stream().findFirst().orElse(null);
    }

    public void insertEvent(NotificationEventDTO event, String channels, String payloadJson, String processingStatus,
            String conflictReason, Instant now) {
        jdbc.update("INSERT INTO notification_event_inbox (event_id, schema_version, event_type, tenant_id, "
                        + "aggregate_type, aggregate_id, aggregate_version, occurred_at, trace_id, recipient_ref, "
                        + "template_code, channels, payload_json, payload_digest, processing_status, conflict_reason, "
                        + "received_at, create_time, update_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                event.eventId(), event.schemaVersion(), event.eventType().name(), event.tenantId(),
                event.aggregateType(), event.aggregateId(), event.aggregateVersion(), Timestamp.from(event.occurredAt()),
                event.traceId(), event.recipientRef(), event.templateCode(), channels, payloadJson, event.payloadDigest(),
                processingStatus, conflictReason, Timestamp.from(now), Timestamp.from(now), Timestamp.from(now));
    }

    public NotificationAggregateCheckpoint lockAggregate(String tenantId, String aggregateType, String aggregateId,
            Instant now) {
        try {
            jdbc.update("INSERT INTO notification_aggregate_checkpoint (tenant_id, aggregate_type, aggregate_id, "
                            + "latest_version, create_time, update_time) VALUES (?, ?, ?, 0, ?, ?)",
                    tenantId, aggregateType, aggregateId, Timestamp.from(now), Timestamp.from(now));
        } catch (DuplicateKeyException ignored) {
            // The existing checkpoint is locked by the select below.
        }
        return jdbc.queryForObject("SELECT latest_version, latest_event_id FROM notification_aggregate_checkpoint "
                        + "WHERE tenant_id = ? AND aggregate_type = ? AND aggregate_id = ? FOR UPDATE",
                (rs, rowNum) -> new NotificationAggregateCheckpoint(rs.getLong("latest_version"),
                        rs.getString("latest_event_id")), tenantId, aggregateType, aggregateId);
    }

    public void updateAggregateCheckpoint(NotificationEventDTO event, Instant now) {
        int updated = jdbc.update("UPDATE notification_aggregate_checkpoint SET latest_version = ?, latest_event_id = ?, "
                        + "update_time = ? WHERE tenant_id = ? AND aggregate_type = ? AND aggregate_id = ?",
                event.aggregateVersion(), event.eventId(), Timestamp.from(now), event.tenantId(),
                event.aggregateType(), event.aggregateId());
        if (updated != 1) throw new IllegalStateException("Notification aggregate checkpoint was not updated");
    }

    public void supersedeOlderEvents(NotificationEventDTO event, Instant now) {
        jdbc.update("UPDATE notification_delivery SET delivery_status = 'SUPPRESSED', update_time = ? "
                        + "WHERE delivery_status IN ('PENDING', 'RETRY_WAITING') AND event_id IN "
                        + "(SELECT event_id FROM notification_event_inbox WHERE tenant_id = ? AND aggregate_type = ? "
                        + "AND aggregate_id = ? AND aggregate_version < ?)",
                Timestamp.from(now), event.tenantId(), event.aggregateType(), event.aggregateId(),
                event.aggregateVersion());
        jdbc.update("UPDATE notification_event_inbox SET processing_status = 'SUPERSEDED', update_time = ? "
                        + "WHERE tenant_id = ? AND aggregate_type = ? AND aggregate_id = ? "
                        + "AND aggregate_version < ? AND processing_status = 'RECEIVED'",
                Timestamp.from(now), event.tenantId(), event.aggregateType(), event.aggregateId(),
                event.aggregateVersion());
    }

    public void markConflict(String eventId, String reason, Instant now) {
        jdbc.update("UPDATE notification_event_inbox SET processing_status = 'MANUAL_REVIEW', conflict_reason = ?, "
                        + "update_time = ? WHERE event_id = ?", reason, Timestamp.from(now), eventId);
    }

    public void insertDeliveries(NotificationEventDTO event, List<String> channels, Instant now) {
        jdbc.batchUpdate("INSERT INTO notification_delivery (notification_id, event_id, tenant_id, recipient_ref, "
                        + "event_type, template_code, template_version, channel, delivery_status, attempt_count, "
                        + "create_time, update_time) VALUES (?, ?, ?, ?, ?, ?, 1, ?, 'PENDING', 0, ?, ?)",
                new BatchPreparedStatementSetter() {
                    @Override
                    public void setValues(java.sql.PreparedStatement statement, int index) throws java.sql.SQLException {
                        statement.setString(1, UUID.randomUUID().toString());
                        statement.setString(2, event.eventId());
                        statement.setString(3, event.tenantId());
                        statement.setString(4, event.recipientRef());
                        statement.setString(5, event.eventType().name());
                        statement.setString(6, event.templateCode());
                        statement.setString(7, channels.get(index));
                        statement.setTimestamp(8, Timestamp.from(now));
                        statement.setTimestamp(9, Timestamp.from(now));
                    }

                    @Override
                    public int getBatchSize() {
                        return channels.size();
                    }
                });
    }

    public void recordRejection(String messageId, String bodyDigest, String reasonCode, Instant now) {
        try {
            jdbc.update("INSERT INTO notification_event_rejection (rocketmq_message_id, body_digest, reason_code, "
                            + "review_status, create_time, update_time) VALUES (?, ?, ?, 'MANUAL_REVIEW', ?, ?)",
                    messageId, bodyDigest, reasonCode, Timestamp.from(now), Timestamp.from(now));
        } catch (DuplicateKeyException exception) {
            String existingDigest = jdbc.query("SELECT body_digest FROM notification_event_rejection "
                            + "WHERE rocketmq_message_id = ?", (rs, rowNum) -> rs.getString("body_digest"), messageId)
                    .stream().findFirst().orElse(null);
            if (existingDigest == null) throw exception;
            if (!existingDigest.equals(bodyDigest)) {
                jdbc.update("UPDATE notification_event_rejection SET reason_code = 'MESSAGE_ID_CONTENT_CONFLICT', "
                                + "review_status = 'MANUAL_REVIEW', update_time = ? WHERE rocketmq_message_id = ?",
                        Timestamp.from(now), messageId);
            }
        }
    }
}
