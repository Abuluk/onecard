package com.onecard.device.mapper;

import com.onecard.device.api.dto.DeviceCommandAckResult;
import com.onecard.device.api.dto.DeviceCommandStatus;
import com.onecard.device.entity.DeviceCommandDeliveryRecord;
import com.onecard.device.entity.DeviceCommandRecord;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@Repository
public class DeviceCommandMapper {

    private static final String COMMAND_COLUMNS = "tenant_id, terminal_id, command_id, idempotency_key, "
            + "command_type, command_version, expected_shadow_version, expires_at, payload_digest, payload_json, "
            + "status, created_by, request_digest, acknowledgement_result, acknowledgement_digest, acknowledgement_payload_json, "
            + "device_reported_at, delivery_attempts, next_delivery_at, delivery_lease_until, create_time, update_time";

    private final JdbcTemplate jdbc;

    public DeviceCommandMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public DeviceCommandRecord findByIdempotencyKey(String tenantId, String terminalId, String idempotencyKey) {
        return find("SELECT " + COMMAND_COLUMNS + " FROM device_command "
                + "WHERE tenant_id = ? AND terminal_id = ? AND idempotency_key = ?",
                tenantId, terminalId, idempotencyKey);
    }

    public DeviceCommandRecord findByCommandId(String tenantId, String terminalId, UUID commandId) {
        return find("SELECT " + COMMAND_COLUMNS + " FROM device_command "
                + "WHERE tenant_id = ? AND terminal_id = ? AND command_id = ?",
                tenantId, terminalId, commandId.toString());
    }

    public List<DeviceCommandDeliveryRecord> findDeliveryHistory(String tenantId, String terminalId, UUID commandId,
            int limit) {
        return jdbc.query("SELECT attempt_number, delivery_status, lease_until, response_digest, failure_type, "
                        + "create_time, update_time FROM device_command_delivery "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND command_id = ? "
                        + "ORDER BY attempt_number ASC LIMIT ?",
                (resultSet, rowNumber) -> new DeviceCommandDeliveryRecord(resultSet.getInt("attempt_number"),
                        resultSet.getString("delivery_status"), resultSet.getTimestamp("lease_until").toInstant(),
                        resultSet.getString("response_digest"), resultSet.getString("failure_type"),
                        resultSet.getTimestamp("create_time").toInstant(),
                        resultSet.getTimestamp("update_time").toInstant()),
                tenantId, terminalId, commandId.toString(), limit);
    }

    public List<DeviceCommandRecord> findForPoll(String tenantId, String terminalId, long afterVersion, int limit,
            Instant now) {
        return jdbc.query("SELECT " + COMMAND_COLUMNS + " FROM device_command "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND command_version > ? AND expires_at > ? "
                        + "AND status IN ('PENDING', 'DISPATCHING', 'DELIVERED', 'AWAITING_ACK', 'RETRY_WAIT') "
                        + "ORDER BY command_version ASC LIMIT ?",
                (resultSet, rowNumber) -> map(resultSet), tenantId, terminalId, afterVersion,
                Timestamp.from(now), limit);
    }

    public List<DeviceCommandRecord> findForDelivery(String tenantId, String terminalId, long afterVersion, int limit,
            Instant now) {
        return jdbc.query("SELECT " + COMMAND_COLUMNS + " FROM device_command "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND expires_at > ? AND next_delivery_at <= ? "
                        + "AND ((status = 'PENDING' AND command_version > ?) OR status = 'RETRY_WAIT') "
                        + "ORDER BY command_version ASC LIMIT ? FOR UPDATE",
                (resultSet, rowNumber) -> map(resultSet), tenantId, terminalId, Timestamp.from(now),
                Timestamp.from(now), afterVersion, limit);
    }

    public void claimForDelivery(List<DeviceCommandRecord> commands, Instant now, Instant leaseUntil) {
        if (commands.isEmpty()) return;
        int[][] updated = jdbc.batchUpdate("UPDATE device_command SET status = 'AWAITING_ACK', "
                        + "delivery_attempts = ?, delivery_lease_until = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND command_id = ? AND status = ? "
                        + "AND delivery_attempts = ? AND next_delivery_at <= ? AND expires_at > ?",
                commands, commands.size(), (statement, command) -> {
                    statement.setInt(1, command.deliveryAttempts() + 1);
                    statement.setTimestamp(2, Timestamp.from(leaseUntil));
                    statement.setTimestamp(3, Timestamp.from(now));
                    statement.setString(4, command.tenantId());
                    statement.setString(5, command.terminalId());
                    statement.setString(6, command.commandId().toString());
                    statement.setString(7, command.status().name());
                    statement.setInt(8, command.deliveryAttempts());
                    statement.setTimestamp(9, Timestamp.from(now));
                    statement.setTimestamp(10, Timestamp.from(now));
                });
        if (Arrays.stream(updated).flatMapToInt(Arrays::stream)
                .anyMatch(count -> count == 0 || count == Statement.EXECUTE_FAILED)) {
            throw new IllegalStateException("A device command delivery claim was changed concurrently");
        }
        jdbc.batchUpdate("INSERT INTO device_command_delivery (tenant_id, terminal_id, command_id, attempt_number, "
                        + "delivery_status, lease_until, create_time, update_time) VALUES (?, ?, ?, ?, 'AWAITING_ACK', ?, ?, ?)",
                commands, commands.size(), (statement, command) -> {
                    statement.setString(1, command.tenantId());
                    statement.setString(2, command.terminalId());
                    statement.setString(3, command.commandId().toString());
                    statement.setInt(4, command.deliveryAttempts() + 1);
                    statement.setTimestamp(5, Timestamp.from(leaseUntil));
                    statement.setTimestamp(6, Timestamp.from(now));
                    statement.setTimestamp(7, Timestamp.from(now));
                });
    }

    public int expireDueForDevice(String tenantId, String terminalId, Instant now) {
        int expired = jdbc.update("UPDATE device_command SET status = 'EXPIRED', delivery_lease_until = NULL, "
                        + "update_time = ? WHERE tenant_id = ? AND terminal_id = ? AND expires_at <= ? "
                        + "AND status IN ('PENDING', 'DISPATCHING', 'DELIVERED', 'AWAITING_ACK', 'RETRY_WAIT')",
                Timestamp.from(now), tenantId, terminalId, Timestamp.from(now));
        expireDeliveryAttempts(tenantId, terminalId, now);
        return expired;
    }

    public int recoverExpiredDeliveries(String tenantId, String terminalId, Instant now, int maximumAttempts,
            List<Instant> retryTimes) {
        return recoverExpiredDeliveries(now, maximumAttempts, retryTimes, tenantId, terminalId);
    }

    public int recoverExpiredDeliveries(Instant now, int maximumAttempts, List<Instant> retryTimes) {
        return recoverExpiredDeliveries(now, maximumAttempts, retryTimes, null, null);
    }

    private int recoverExpiredDeliveries(Instant now, int maximumAttempts, List<Instant> retryTimes,
            String tenantId, String terminalId) {
        if (retryTimes.size() != maximumAttempts - 1) {
            throw new IllegalArgumentException("Retry schedule must define every retry before the attempt limit");
        }
        String scope = tenantId == null ? "" : " AND tenant_id = ? AND terminal_id = ?";
        StringBuilder retrySchedule = new StringBuilder("CASE delivery_attempts ");
        for (int attempt = 1; attempt < maximumAttempts; attempt++) {
            retrySchedule.append("WHEN ").append(attempt).append(" THEN ? ");
        }
        retrySchedule.append("ELSE ? END");
        List<Object> commandParameters = new ArrayList<>();
        commandParameters.add(maximumAttempts);
        retryTimes.forEach(time -> commandParameters.add(Timestamp.from(time)));
        commandParameters.add(Timestamp.from(now));
        commandParameters.add(Timestamp.from(now));
        commandParameters.add(Timestamp.from(now));
        commandParameters.add(Timestamp.from(now));
        if (tenantId != null) {
            commandParameters.add(tenantId);
            commandParameters.add(terminalId);
        }
        int recovered = jdbc.update("UPDATE device_command SET status = CASE WHEN delivery_attempts >= ? "
                        + "THEN 'DEAD_LETTERED' ELSE 'RETRY_WAIT' END, next_delivery_at = " + retrySchedule
                        + ", delivery_lease_until = NULL, update_time = ? WHERE status = 'AWAITING_ACK' "
                        + "AND delivery_lease_until <= ? AND expires_at > ?" + scope,
                commandParameters.toArray());
        String deliveryScope = tenantId == null ? "" : " AND command.tenant_id = ? AND command.terminal_id = ?";
        List<Object> deliveryParameters = new ArrayList<>();
        deliveryParameters.add(maximumAttempts);
        deliveryParameters.add(Timestamp.from(now));
        deliveryParameters.add(Timestamp.from(now));
        if (tenantId != null) {
            deliveryParameters.add(tenantId);
            deliveryParameters.add(terminalId);
        }
        jdbc.update("UPDATE device_command_delivery SET delivery_status = CASE WHEN attempt_number >= ? "
                        + "THEN 'DEAD_LETTERED' ELSE 'RETRY_WAIT' END, failure_type = 'ACK_TIMEOUT', update_time = ? "
                        + "WHERE delivery_status = 'AWAITING_ACK' AND lease_until <= ? AND EXISTS ("
                        + "SELECT 1 FROM device_command command WHERE command.tenant_id = device_command_delivery.tenant_id "
                        + "AND command.terminal_id = device_command_delivery.terminal_id "
                        + "AND command.command_id = device_command_delivery.command_id "
                        + "AND command.delivery_attempts = device_command_delivery.attempt_number "
                        + "AND command.status IN ('RETRY_WAIT', 'DEAD_LETTERED')" + deliveryScope + ")",
                deliveryParameters.toArray());
        return recovered;
    }

    public int expireDue(Instant now) {
        int expired = jdbc.update("UPDATE device_command SET status = 'EXPIRED', delivery_lease_until = NULL, "
                        + "update_time = ? WHERE expires_at <= ? "
                        + "AND status IN ('PENDING', 'DISPATCHING', 'DELIVERED', 'AWAITING_ACK', 'RETRY_WAIT')",
                Timestamp.from(now), Timestamp.from(now));
        expireDeliveryAttempts(null, null, now);
        return expired;
    }

    private void expireDeliveryAttempts(String tenantId, String terminalId, Instant now) {
        String scope = tenantId == null ? "" : " AND command.tenant_id = ? AND command.terminal_id = ?";
        List<Object> parameters = new ArrayList<>();
        parameters.add(Timestamp.from(now));
        parameters.add(Timestamp.from(now));
        if (tenantId != null) {
            parameters.add(tenantId);
            parameters.add(terminalId);
        }
        jdbc.update("UPDATE device_command_delivery SET delivery_status = 'EXPIRED', "
                        + "failure_type = 'COMMAND_EXPIRED', update_time = ? "
                        + "WHERE delivery_status IN ('AWAITING_ACK', 'RETRY_WAIT') AND EXISTS ("
                        + "SELECT 1 FROM device_command command WHERE command.tenant_id = device_command_delivery.tenant_id "
                        + "AND command.terminal_id = device_command_delivery.terminal_id "
                        + "AND command.command_id = device_command_delivery.command_id AND command.status = 'EXPIRED' "
                        + "AND command.expires_at <= ?" + scope + ")",
                parameters.toArray());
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

    public int acknowledgeLatestDelivery(DeviceCommandRecord command, String responseDigest, Instant updatedAt) {
        return jdbc.update("UPDATE device_command_delivery SET delivery_status = 'ACKNOWLEDGED', "
                        + "response_digest = ?, failure_type = NULL, update_time = ? "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND command_id = ? AND attempt_number = ? "
                        + "AND delivery_status IN ('AWAITING_ACK', 'RETRY_WAIT')",
                responseDigest, Timestamp.from(updatedAt), command.tenantId(), command.terminalId(),
                command.commandId().toString(), command.deliveryAttempts());
    }

    public int cancel(UUID commandId, String tenantId, String terminalId, Instant updatedAt) {
        int cancelled = jdbc.update("UPDATE device_command SET status = 'CANCELLED', delivery_lease_until = NULL, update_time = ? "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND command_id = ? "
                        + "AND status IN ('PENDING', 'DISPATCHING', 'DELIVERED', 'AWAITING_ACK', 'RETRY_WAIT') "
                        + "AND expires_at > ?",
                Timestamp.from(updatedAt), tenantId, terminalId, commandId.toString(), Timestamp.from(updatedAt));
        if (cancelled == 1) {
            jdbc.update("UPDATE device_command_delivery SET delivery_status = 'CANCELLED', "
                            + "failure_type = 'MANAGEMENT_CANCELLED', update_time = ? "
                            + "WHERE tenant_id = ? AND terminal_id = ? AND command_id = ? "
                            + "AND delivery_status IN ('AWAITING_ACK', 'RETRY_WAIT')",
                    Timestamp.from(updatedAt), tenantId, terminalId, commandId.toString());
        }
        return cancelled;
    }

    public long ensureVersionCursor(String tenantId, String terminalId) {
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("MERGE INTO device_command_sequence target "
                        + "USING (VALUES (?, ?, ?)) source(tenant_id, terminal_id, changed_at) "
                        + "ON target.tenant_id = source.tenant_id AND target.terminal_id = source.terminal_id "
                        + "WHEN NOT MATCHED THEN INSERT (tenant_id, terminal_id, next_command_version, create_time, "
                        + "update_time) VALUES (source.tenant_id, source.terminal_id, 1, source.changed_at, "
                        + "source.changed_at)", tenantId, terminalId, now);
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
                instantValue(resultSet.getTimestamp("device_reported_at")), resultSet.getInt("delivery_attempts"),
                resultSet.getTimestamp("next_delivery_at").toInstant(),
                instantValue(resultSet.getTimestamp("delivery_lease_until")),
                resultSet.getTimestamp("create_time").toInstant(), resultSet.getTimestamp("update_time").toInstant());
    }

    private static DeviceCommandAckResult enumValue(String value) {
        return value == null ? null : DeviceCommandAckResult.valueOf(value);
    }

    private static Instant instantValue(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
