package com.onecard.device.mapper;

import com.onecard.device.entity.DeviceShadowOperationRecord;
import com.onecard.device.entity.DeviceShadowRecord;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

@Repository
public class DeviceShadowMapper {

    private static final String SHADOW_COLUMNS = "tenant_id, terminal_id, desired_version, desired_state_json, "
            + "desired_digest, desired_updated_at, reported_version, reported_state_json, reported_digest, "
            + "reported_updated_at";
    private static final String OPERATION_COLUMNS = "tenant_id, terminal_id, idempotency_key, request_digest, "
            + "result_version, result_state_json, result_digest, result_updated_at";

    private final JdbcTemplate jdbc;

    public DeviceShadowMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public DeviceShadowRecord find(String tenantId, String terminalId) {
        return findShadow("SELECT " + SHADOW_COLUMNS + " FROM device_shadow "
                + "WHERE tenant_id = ? AND terminal_id = ?", tenantId, terminalId);
    }

    public DeviceShadowRecord findForUpdate(String tenantId, String terminalId) {
        return findShadow("SELECT " + SHADOW_COLUMNS + " FROM device_shadow "
                + "WHERE tenant_id = ? AND terminal_id = ? FOR UPDATE", tenantId, terminalId);
    }

    public void ensureState(String tenantId, String terminalId, String emptyStateJson, String emptyDigest,
            Instant now) {
        Timestamp timestamp = Timestamp.from(now);
        jdbc.update("MERGE INTO device_shadow target "
                        + "USING (VALUES (?, ?, ?, ?, ?)) source(tenant_id, terminal_id, empty_state_json, "
                        + "empty_digest, changed_at) "
                        + "ON target.tenant_id = source.tenant_id AND target.terminal_id = source.terminal_id "
                        + "WHEN NOT MATCHED THEN INSERT (tenant_id, terminal_id, desired_version, desired_state_json, "
                        + "desired_digest, desired_updated_at, reported_version, reported_state_json, reported_digest, "
                        + "create_time, update_time) VALUES (source.tenant_id, source.terminal_id, 0, "
                        + "source.empty_state_json, source.empty_digest, source.changed_at, 0, source.empty_state_json, "
                        + "source.empty_digest, source.changed_at, source.changed_at)",
                tenantId, terminalId, emptyStateJson, emptyDigest, timestamp);
    }

    public int updateDesired(String tenantId, String terminalId, long expectedVersion, long newVersion,
            String stateJson, String digest, Instant updatedAt) {
        return jdbc.update("UPDATE device_shadow SET desired_version = ?, desired_state_json = ?, "
                        + "desired_digest = ?, desired_updated_at = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND desired_version = ?",
                newVersion, stateJson, digest, Timestamp.from(updatedAt), Timestamp.from(updatedAt),
                tenantId, terminalId, expectedVersion);
    }

    public int updateReported(String tenantId, String terminalId, long expectedVersion, long newVersion,
            String stateJson, String digest, Instant updatedAt) {
        return jdbc.update("UPDATE device_shadow SET reported_version = ?, reported_state_json = ?, "
                        + "reported_digest = ?, reported_updated_at = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND reported_version = ?",
                newVersion, stateJson, digest, Timestamp.from(updatedAt), Timestamp.from(updatedAt),
                tenantId, terminalId, expectedVersion);
    }

    public DeviceShadowOperationRecord findOperation(String tenantId, String terminalId, String idempotencyKey) {
        List<DeviceShadowOperationRecord> operations = jdbc.query("SELECT " + OPERATION_COLUMNS
                        + " FROM device_shadow_operation WHERE tenant_id = ? AND terminal_id = ? AND idempotency_key = ?",
                (resultSet, rowNumber) -> new DeviceShadowOperationRecord(resultSet.getString("tenant_id"),
                        resultSet.getString("terminal_id"), resultSet.getString("idempotency_key"),
                        resultSet.getString("request_digest"), resultSet.getLong("result_version"),
                        resultSet.getString("result_state_json"), resultSet.getString("result_digest"),
                        resultSet.getTimestamp("result_updated_at").toInstant()),
                tenantId, terminalId, idempotencyKey);
        return operations.isEmpty() ? null : operations.getFirst();
    }

    public void insertOperation(DeviceShadowOperationRecord operation) {
        jdbc.update("INSERT INTO device_shadow_operation (tenant_id, terminal_id, idempotency_key, request_digest, "
                        + "result_version, result_state_json, result_digest, result_updated_at, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                operation.tenantId(), operation.terminalId(), operation.idempotencyKey(), operation.requestDigest(),
                operation.resultVersion(), operation.resultStateJson(), operation.resultDigest(),
                Timestamp.from(operation.resultUpdatedAt()), Timestamp.from(operation.resultUpdatedAt()),
                Timestamp.from(operation.resultUpdatedAt()));
    }

    private DeviceShadowRecord findShadow(String sql, Object... arguments) {
        List<DeviceShadowRecord> shadows = jdbc.query(sql, (resultSet, rowNumber) ->
                new DeviceShadowRecord(resultSet.getString("tenant_id"), resultSet.getString("terminal_id"),
                        resultSet.getLong("desired_version"), resultSet.getString("desired_state_json"),
                        resultSet.getString("desired_digest"), resultSet.getTimestamp("desired_updated_at").toInstant(),
                        resultSet.getLong("reported_version"), resultSet.getString("reported_state_json"),
                        resultSet.getString("reported_digest"), instantValue(resultSet.getTimestamp("reported_updated_at"))),
                arguments);
        return shadows.isEmpty() ? null : shadows.getFirst();
    }

    private static Instant instantValue(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
