package com.onecard.device.mapper;

import com.onecard.device.entity.DeviceOutboxReplayOperation;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;

@Repository
public class DeviceOutboxReplayMapper {

    private final JdbcTemplate jdbc;

    public DeviceOutboxReplayMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public DeviceOutboxReplayOperation find(String tenantId, String terminalId, String idempotencyKey) {
        List<DeviceOutboxReplayOperation> operations = jdbc.query("SELECT tenant_id, terminal_id, idempotency_key, "
                        + "event_id, actor_client_id, previous_attempts, replayed_at "
                        + "FROM device_outbox_replay_operation WHERE tenant_id = ? AND terminal_id = ? "
                        + "AND idempotency_key = ?",
                (resultSet, rowNumber) -> new DeviceOutboxReplayOperation(resultSet.getString("tenant_id"),
                        resultSet.getString("terminal_id"), resultSet.getString("idempotency_key"),
                        UUID.fromString(resultSet.getString("event_id")), resultSet.getString("actor_client_id"),
                        resultSet.getInt("previous_attempts"), resultSet.getTimestamp("replayed_at").toInstant()),
                tenantId, terminalId, idempotencyKey);
        return operations.isEmpty() ? null : operations.getFirst();
    }

    public void insert(DeviceOutboxReplayOperation operation) {
        jdbc.update("INSERT INTO device_outbox_replay_operation (tenant_id, terminal_id, idempotency_key, event_id, "
                        + "actor_client_id, previous_attempts, replayed_at, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                operation.tenantId(), operation.terminalId(), operation.idempotencyKey(),
                operation.eventId().toString(), operation.actorClientId(), operation.previousAttempts(),
                Timestamp.from(operation.replayedAt()), Timestamp.from(operation.replayedAt()),
                Timestamp.from(operation.replayedAt()));
    }
}
