package com.onecard.device.mapper;

import com.onecard.device.entity.DeviceOutboxEvent;
import com.onecard.device.entity.DeviceOutboxState;
import com.onecard.device.entity.DeviceOutboxType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Repository
public class DeviceOutboxMapper {

    private final JdbcTemplate jdbc;

    public DeviceOutboxMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(DeviceOutboxEvent event, Instant now) {
        jdbc.update("INSERT INTO device_outbox (event_id, tenant_id, terminal_id, message_id, local_seq_no, "
                        + "event_type, schema_version, payload_json, occurred_at, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", event.eventId().toString(), event.tenantId(),
                event.terminalId(), event.messageId().toString(), event.localSeqNo(), event.eventType().name(),
                event.schemaVersion(), event.payloadJson(), Timestamp.from(event.occurredAt()), Timestamp.from(now),
                Timestamp.from(now));
    }

    public void insertAll(List<DeviceOutboxEvent> events, Instant now) {
        if (events.isEmpty()) return;
        jdbc.batchUpdate("INSERT INTO device_outbox (event_id, tenant_id, terminal_id, message_id, local_seq_no, "
                        + "event_type, schema_version, payload_json, occurred_at, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", events, events.size(), (statement, event) -> {
                            statement.setString(1, event.eventId().toString());
                            statement.setString(2, event.tenantId());
                            statement.setString(3, event.terminalId());
                            statement.setString(4, event.messageId().toString());
                            statement.setLong(5, event.localSeqNo());
                            statement.setString(6, event.eventType().name());
                            statement.setInt(7, event.schemaVersion());
                            statement.setString(8, event.payloadJson());
                            statement.setTimestamp(9, Timestamp.from(event.occurredAt()));
                            statement.setTimestamp(10, Timestamp.from(now));
                            statement.setTimestamp(11, Timestamp.from(now));
                        });
    }

    public DeviceOutboxState findForReplayForUpdate(String tenantId, String terminalId, UUID eventId) {
        List<DeviceOutboxState> events = jdbc.query("SELECT event_id, tenant_id, terminal_id, delivery_status, "
                        + "attempts, last_error FROM device_outbox "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND event_id = ? FOR UPDATE",
                (resultSet, rowNumber) -> new DeviceOutboxState(UUID.fromString(resultSet.getString("event_id")),
                        resultSet.getString("tenant_id"), resultSet.getString("terminal_id"),
                        resultSet.getString("delivery_status"), resultSet.getInt("attempts"),
                        resultSet.getString("last_error")),
                tenantId, terminalId, eventId.toString());
        return events.isEmpty() ? null : events.getFirst();
    }

    public int queueManualReviewReplay(String tenantId, String terminalId, UUID eventId, Instant now) {
        return jdbc.update("UPDATE device_outbox SET delivery_status = 'PENDING', attempts = 0, "
                        + "next_attempt_at = ?, claimed_until = NULL, published_at = NULL, last_error = NULL, "
                        + "update_time = ? WHERE tenant_id = ? AND terminal_id = ? AND event_id = ? "
                        + "AND delivery_status = 'MANUAL_REVIEW'",
                Timestamp.from(now), Timestamp.from(now), tenantId, terminalId, eventId.toString());
    }

    public List<Pending> pending(int limit, Instant now) {
        List<Pending> consumption = pendingConsumption(limit, now);
        if (consumption.size() == limit) return consumption;

        List<Pending> background = pendingBackground(limit - consumption.size(), now);
        List<Pending> result = new ArrayList<>(consumption.size() + background.size());
        result.addAll(consumption);
        result.addAll(background);
        return result;
    }

    public List<Pending> pendingConsumption(int limit, Instant now) {
        return jdbc.query("SELECT event_id, tenant_id, terminal_id, message_id, local_seq_no, event_type, "
                        + "schema_version, payload_json, occurred_at, attempts FROM device_outbox "
                        + "WHERE delivery_status = 'PENDING' AND event_type = 'CONSUMPTION' "
                        + "AND next_attempt_at <= ? AND (claimed_until IS NULL OR claimed_until <= ?) "
                        + "ORDER BY next_attempt_at, event_id LIMIT ?", DeviceOutboxMapper::mapPending,
                Timestamp.from(now), Timestamp.from(now), limit);
    }

    public List<Pending> pendingBackground(int limit, Instant now) {
        return jdbc.query("SELECT event_id, tenant_id, terminal_id, message_id, local_seq_no, "
                        + "event_type, schema_version, payload_json, occurred_at, attempts FROM device_outbox "
                        + "WHERE delivery_status = 'PENDING' AND event_type IN ('ACCESS', 'VERIFICATION') "
                        + "AND next_attempt_at <= ? AND (claimed_until IS NULL OR claimed_until <= ?) "
                        + "ORDER BY next_attempt_at, event_id LIMIT ?", DeviceOutboxMapper::mapPending,
                Timestamp.from(now), Timestamp.from(now), limit);
    }

    public List<Pending> pendingAccess(int limit, Instant now) {
        return pendingType("ACCESS", limit, now);
    }

    public List<Pending> pendingDeviceState(int limit, Instant now) {
        return pendingType("DEVICE_STATE", limit, now);
    }

    public List<Pending> pendingCommands(int limit, Instant now) {
        return pendingType("DEVICE_COMMAND", limit, now);
    }

    private List<Pending> pendingType(String eventType, int limit, Instant now) {
        return jdbc.query("SELECT event_id, tenant_id, terminal_id, message_id, local_seq_no, event_type, "
                        + "schema_version, payload_json, occurred_at, attempts FROM device_outbox "
                        + "WHERE delivery_status = 'PENDING' AND event_type = ? "
                        + "AND next_attempt_at <= ? AND (claimed_until IS NULL OR claimed_until <= ?) "
                        + "ORDER BY next_attempt_at, event_id LIMIT ?", DeviceOutboxMapper::mapPending,
                eventType, Timestamp.from(now), Timestamp.from(now), limit);
    }

    private static Pending mapPending(java.sql.ResultSet resultSet, int rowNumber) throws java.sql.SQLException {
        return new Pending(new DeviceOutboxEvent(UUID.fromString(resultSet.getString("event_id")),
                resultSet.getString("tenant_id"), resultSet.getString("terminal_id"),
                UUID.fromString(resultSet.getString("message_id")), resultSet.getLong("local_seq_no"),
                DeviceOutboxType.valueOf(resultSet.getString("event_type")), resultSet.getInt("schema_version"),
                resultSet.getString("payload_json"), resultSet.getTimestamp("occurred_at").toInstant()),
                resultSet.getInt("attempts"));
    }

    public long countPending() {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM device_outbox WHERE delivery_status = 'PENDING'",
                Long.class);
        return count == null ? 0 : count;
    }

    public long countManualReview() {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM device_outbox WHERE delivery_status = 'MANUAL_REVIEW'",
                Long.class);
        return count == null ? 0 : count;
    }

    public long oldestPendingAgeSeconds() {
        Timestamp oldestPendingTime = jdbc.queryForObject("SELECT MIN(create_time) FROM device_outbox "
                + "WHERE delivery_status = 'PENDING'", Timestamp.class);
        return oldestPendingTime == null ? 0 : Math.max(0, Duration.between(oldestPendingTime.toInstant(),
                Instant.now()).getSeconds());
    }

    public boolean claim(Pending pending, Instant now, int claimSeconds) {
        return jdbc.update("UPDATE device_outbox SET attempts = ?, claimed_until = ?, update_time = ? "
                        + "WHERE event_id = ? AND delivery_status = 'PENDING' AND attempts = ? "
                        + "AND next_attempt_at <= ? AND (claimed_until IS NULL OR claimed_until <= ?)",
                pending.attempts() + 1, Timestamp.from(now.plusSeconds(claimSeconds)), Timestamp.from(now),
                pending.event().eventId().toString(), pending.attempts(), Timestamp.from(now), Timestamp.from(now)) == 1;
    }

    public boolean published(Pending pending, Instant now) {
        return jdbc.update("UPDATE device_outbox SET delivery_status = 'PUBLISHED', published_at = ?, "
                        + "claimed_until = NULL, last_error = NULL, update_time = ? "
                        + "WHERE event_id = ? AND delivery_status = 'PENDING' AND attempts = ?",
                Timestamp.from(now), Timestamp.from(now), pending.event().eventId().toString(), pending.attempts() + 1) == 1;
    }

    public boolean failed(Pending pending, Instant now, int retrySeconds, String status, String error) {
        return jdbc.update("UPDATE device_outbox SET delivery_status = ?, next_attempt_at = ?, claimed_until = NULL, "
                        + "last_error = ?, update_time = ? WHERE event_id = ? AND delivery_status = 'PENDING' "
                        + "AND attempts = ?", status, Timestamp.from(now.plusSeconds(retrySeconds)), error,
                Timestamp.from(now), pending.event().eventId().toString(), pending.attempts() + 1) == 1;
    }

    public record Pending(DeviceOutboxEvent event, int attempts) {
    }
}
