package com.onecard.device.mapper;

import com.onecard.device.api.dto.DeviceCommandAckResult;
import com.onecard.device.api.dto.DeviceCommandStatus;
import com.onecard.device.entity.DeviceCommandRecord;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class DeviceCommandMapper {

    private static final String COMMAND_COLUMNS = "tenant_id, terminal_id, command_id, idempotency_key, "
            + "command_type, command_version, expected_shadow_version, expires_at, payload_digest, payload_json, "
            + "status, created_by, request_digest, acknowledgement_result, acknowledgement_digest, acknowledgement_payload_json, "
            + "device_reported_at, create_time, update_time";

    private final JdbcTemplate jdbc;

    public DeviceCommandMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public DeviceCommandRecord findByIdempotencyKey(String tenantId, String terminalId, String idempotencyKey) {
        return find("SELECT " + COMMAND_COLUMNS + " FROM device_command "
                + "WHERE tenant_id = ? AND terminal_id = ? AND idempotency_key = ?",
                tenantId, terminalId, idempotencyKey);
    }

    public List<DeviceCommandRecord> findForPoll(String tenantId, String terminalId, long afterVersion, int limit,
            Instant now) {
        jdbc.update("UPDATE device_command SET status = 'EXPIRED', update_time = ? "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND expires_at <= ? "
                        + "AND status IN ('PENDING', 'DISPATCHING', 'DELIVERED', 'AWAITING_ACK', 'RETRY_WAIT')",
                Timestamp.from(now), tenantId, terminalId, Timestamp.from(now));
        return jdbc.query("SELECT " + COMMAND_COLUMNS + " FROM device_command "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND command_version > ? "
                        + "AND status IN ('PENDING', 'DISPATCHING', 'DELIVERED', 'AWAITING_ACK', 'RETRY_WAIT') "
                        + "AND expires_at > ? ORDER BY command_version ASC LIMIT ?",
                (resultSet, rowNumber) -> map(resultSet), tenantId, terminalId, afterVersion, Timestamp.from(now), limit);
    }

    public DeviceCommandRecord findByCommandIdForUpdate(String tenantId, String terminalId, UUID commandId) {
        return find("SELECT " + COMMAND_COLUMNS + " FROM device_command "
                + "WHERE tenant_id = ? AND terminal_id = ? AND command_id = ? FOR UPDATE",
                tenantId, terminalId, commandId.toString());
    }

    public int acknowledge(UUID commandId, String tenantId, String terminalId, DeviceCommandAckResult result,
            String resultDigest, String resultPayloadJson, Instant deviceReportedAt, Instant updatedAt) {
        return jdbc.update("UPDATE device_command SET status = 'ACKNOWLEDGED', acknowledgement_result = ?, "
                        + "acknowledgement_digest = ?, acknowledgement_payload_json = ?, device_reported_at = ?, "
                        + "update_time = ? WHERE tenant_id = ? AND terminal_id = ? AND command_id = ?",
                result.name(), resultDigest, resultPayloadJson, Timestamp.from(deviceReportedAt), Timestamp.from(updatedAt),
                tenantId, terminalId, commandId.toString());
    }

    public int cancel(UUID commandId, String tenantId, String terminalId, Instant updatedAt) {
        return jdbc.update("UPDATE device_command SET status = 'CANCELLED', update_time = ? "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND command_id = ? "
                        + "AND status IN ('PENDING', 'DISPATCHING', 'DELIVERED', 'AWAITING_ACK', 'RETRY_WAIT') "
                        + "AND expires_at > ?",
                Timestamp.from(updatedAt), tenantId, terminalId, commandId.toString(), Timestamp.from(updatedAt));
    }

    public int expireDue(Instant now) {
        return jdbc.update("UPDATE device_command SET status = 'EXPIRED', update_time = ? "
                        + "WHERE expires_at <= ? "
                        + "AND status IN ('PENDING', 'DISPATCHING', 'DELIVERED', 'AWAITING_ACK', 'RETRY_WAIT')",
                Timestamp.from(now), Timestamp.from(now));
    }

    public long ensureVersionCursor(String tenantId, String terminalId) {
        try {
            jdbc.update("INSERT INTO device_command_sequence (tenant_id, terminal_id, next_command_version, "
                            + "create_time, update_time) VALUES (?, ?, 1, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))",
                    tenantId, terminalId);
        } catch (DuplicateKeyException ignored) {
            // Another command transaction initialized this device cursor.
        }
        Long nextVersion = jdbc.queryForObject("SELECT next_command_version FROM device_command_sequence "
                        + "WHERE tenant_id = ? AND terminal_id = ? FOR UPDATE", Long.class, tenantId, terminalId);
        if (nextVersion == null) throw new IllegalStateException("Device command version cursor is missing");
        return nextVersion;
    }

    public void insert(DeviceCommandRecord command) {
        jdbc.update("INSERT INTO device_command (tenant_id, terminal_id, command_id, idempotency_key, "
                        + "command_type, command_version, expected_shadow_version, expires_at, payload_digest, "
                        + "payload_json, status, created_by, request_digest, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                command.tenantId(), command.terminalId(), command.commandId().toString(), command.idempotencyKey(),
                command.commandType(), command.commandVersion(), command.expectedShadowVersion(),
                Timestamp.from(command.expiresAt()), command.payloadDigest(), command.payloadJson(),
                command.status().name(), command.createdBy(), command.requestDigest(),
                Timestamp.from(command.createdAt()), Timestamp.from(command.updatedAt()));
        int updated = jdbc.update("UPDATE device_command_sequence SET next_command_version = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND terminal_id = ?",
                command.commandVersion() + 1, Timestamp.from(command.createdAt()),
                command.tenantId(), command.terminalId());
        if (updated != 1) throw new IllegalStateException("Device command version cursor was not advanced");
    }

    private DeviceCommandRecord find(String sql, Object... args) {
        List<DeviceCommandRecord> commands = jdbc.query(sql, (resultSet, rowNumber) ->
                map(resultSet),
                args);
        return commands.isEmpty() ? null : commands.getFirst();
    }

    private static DeviceCommandRecord map(java.sql.ResultSet resultSet) throws java.sql.SQLException {
        return new DeviceCommandRecord(resultSet.getString("tenant_id"), resultSet.getString("terminal_id"),
                UUID.fromString(resultSet.getString("command_id")), resultSet.getString("idempotency_key"),
                resultSet.getString("command_type"), resultSet.getLong("command_version"),
                (Long) resultSet.getObject("expected_shadow_version"), resultSet.getTimestamp("expires_at").toInstant(),
                resultSet.getString("payload_digest"), resultSet.getString("payload_json"),
                DeviceCommandStatus.valueOf(resultSet.getString("status")), resultSet.getString("created_by"),
                resultSet.getString("request_digest"), enumValue(resultSet.getString("acknowledgement_result")),
                resultSet.getString("acknowledgement_digest"), resultSet.getString("acknowledgement_payload_json"),
                instantValue(resultSet.getTimestamp("device_reported_at")),
                resultSet.getTimestamp("create_time").toInstant(), resultSet.getTimestamp("update_time").toInstant());
    }

    private static DeviceCommandAckResult enumValue(String value) {
        return value == null ? null : DeviceCommandAckResult.valueOf(value);
    }

    private static Instant instantValue(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
