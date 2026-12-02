package com.onecard.transaction.mapper;

import com.onecard.transaction.entity.DeviceConsumptionDlqReplayOperation;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class DeviceConsumptionDlqReplayMapper {

    private final JdbcTemplate jdbc;

    public DeviceConsumptionDlqReplayMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(DeviceConsumptionDlqReplayOperation operation, Instant now) {
        Timestamp timestamp = Timestamp.from(now);
        jdbc.update("INSERT INTO device_consumption_dlq_replay_operation (idempotency_key, message_id, "
                        + "broker_message_id, source_topic, payload_digest, actor_client_id, trace_id, replay_status, "
                        + "attempt, lease_until, create_time, update_time) VALUES (?, ?, ?, ?, ?, ?, ?, "
                        + "'IN_PROGRESS', 1, ?, ?, ?)",
                operation.idempotencyKey(), operation.messageId().toString(), operation.brokerMessageId(),
                operation.sourceTopic(), operation.payloadDigest(), operation.actorClientId(), operation.traceId(),
                Timestamp.from(operation.leaseUntil()), timestamp, timestamp);
    }

    public DeviceConsumptionDlqReplayOperation find(String idempotencyKey) {
        List<DeviceConsumptionDlqReplayOperation> operations = jdbc.query(
                "SELECT idempotency_key, message_id, broker_message_id, source_topic, payload_digest, "
                        + "actor_client_id, trace_id, replay_status, attempt, lease_until, completed_at, failure_type "
                        + "FROM device_consumption_dlq_replay_operation "
                        + "WHERE idempotency_key = ?",
                (resultSet, rowNumber) -> map(resultSet), idempotencyKey);
        return operations.isEmpty() ? null : operations.getFirst();
    }

    public int renewExpiredLease(String idempotencyKey, Instant now, Instant leaseUntil) {
        return jdbc.update("UPDATE device_consumption_dlq_replay_operation SET attempt = attempt + 1, "
                        + "lease_until = ?, update_time = ? WHERE idempotency_key = ? "
                        + "AND replay_status = 'IN_PROGRESS' AND lease_until <= ?",
                Timestamp.from(leaseUntil), Timestamp.from(now), idempotencyKey, Timestamp.from(now));
    }

    public int complete(String idempotencyKey, String replayStatus, String failureType, Instant now) {
        return jdbc.update("UPDATE device_consumption_dlq_replay_operation SET replay_status = ?, lease_until = NULL, "
                        + "completed_at = ?, failure_type = ?, update_time = ? WHERE idempotency_key = ? "
                        + "AND replay_status = 'IN_PROGRESS'",
                replayStatus, Timestamp.from(now), failureType, Timestamp.from(now), idempotencyKey);
    }

    private static DeviceConsumptionDlqReplayOperation map(java.sql.ResultSet resultSet) throws java.sql.SQLException {
        Timestamp leaseUntil = resultSet.getTimestamp("lease_until");
        Timestamp completedAt = resultSet.getTimestamp("completed_at");
        return new DeviceConsumptionDlqReplayOperation(resultSet.getString("idempotency_key"),
                UUID.fromString(resultSet.getString("message_id")), resultSet.getString("broker_message_id"),
                resultSet.getString("source_topic"), resultSet.getString("payload_digest"),
                resultSet.getString("actor_client_id"), resultSet.getString("trace_id"),
                resultSet.getString("replay_status"),
                resultSet.getInt("attempt"), leaseUntil == null ? null : leaseUntil.toInstant(),
                completedAt == null ? null : completedAt.toInstant(), resultSet.getString("failure_type"));
    }
}
