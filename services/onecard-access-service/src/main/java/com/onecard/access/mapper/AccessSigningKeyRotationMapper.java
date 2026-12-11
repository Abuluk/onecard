package com.onecard.access.mapper;

import com.onecard.access.entity.AccessSigningKeyRotation;
import com.onecard.access.entity.AccessSigningKeyRotationTarget;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class AccessSigningKeyRotationMapper {

    private static final String ROTATION_COLUMNS = "rotation_id, tenant_id, idempotency_key, previous_key_id, "
            + "replacement_key_id, replacement_public_key_x509_base64, rotation_status, created_by, timeout_at, "
            + "retire_at, failure_code, create_time, update_time";

    private final JdbcTemplate jdbc;

    public AccessSigningKeyRotationMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void lockTenant(String tenantId, Instant now) {
        try {
            jdbc.update("INSERT INTO access_signing_key_rotation_scope (tenant_id, active_rotation_id, update_time) "
                            + "VALUES (?, NULL, ?)", tenantId, Timestamp.from(now));
        } catch (DuplicateKeyException duplicate) {
            // The tenant row serializes rotation creation and completion.
        }
        jdbc.query("SELECT active_rotation_id FROM access_signing_key_rotation_scope WHERE tenant_id = ? FOR UPDATE",
                (resultSet, rowNumber) -> resultSet.getString("active_rotation_id"), tenantId);
    }

    public UUID findActiveRotationId(String tenantId) {
        List<String> rows = jdbc.query("SELECT active_rotation_id FROM access_signing_key_rotation_scope "
                        + "WHERE tenant_id = ?",
                (resultSet, rowNumber) -> resultSet.getString("active_rotation_id"), tenantId);
        return rows.isEmpty() || rows.getFirst() == null ? null : UUID.fromString(rows.getFirst());
    }

    public AccessSigningKeyRotation findByIdempotencyKey(String tenantId, String idempotencyKey) {
        return findOne("SELECT " + ROTATION_COLUMNS + " FROM access_signing_key_rotation "
                + "WHERE tenant_id = ? AND idempotency_key = ?", tenantId, idempotencyKey);
    }

    public AccessSigningKeyRotation find(String tenantId, UUID rotationId) {
        return findOne("SELECT " + ROTATION_COLUMNS + " FROM access_signing_key_rotation "
                + "WHERE tenant_id = ? AND rotation_id = ?", tenantId, rotationId.toString());
    }

    public List<AccessSigningKeyRotation> findActive(int limit) {
        return jdbc.query("SELECT " + ROTATION_COLUMNS + " FROM access_signing_key_rotation "
                        + "WHERE rotation_status IN ('PREPARING', 'PROMOTING', 'RETIRING', 'ABORTING') "
                        + "ORDER BY create_time LIMIT ?",
                (resultSet, rowNumber) -> mapRotation(resultSet), limit);
    }

    public void insert(AccessSigningKeyRotation rotation, List<String> deviceIds) {
        jdbc.update("INSERT INTO access_signing_key_rotation (" + ROTATION_COLUMNS + ") "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                rotation.rotationId().toString(), rotation.tenantId(), rotation.idempotencyKey(),
                rotation.previousKeyId(), rotation.replacementKeyId(), rotation.replacementPublicKeyX509Base64(),
                rotation.status().name(), rotation.createdBy(), Timestamp.from(rotation.timeoutAt()),
                rotation.retireAt() == null ? null : Timestamp.from(rotation.retireAt()), rotation.failureCode(),
                Timestamp.from(rotation.createdAt()), Timestamp.from(rotation.updatedAt()));
        jdbc.batchUpdate("INSERT INTO access_signing_key_rotation_target (tenant_id, rotation_id, device_id, "
                        + "target_status, command_id, delivery_attempts, last_error_code, create_time, update_time) "
                        + "VALUES (?, ?, ?, 'PREPARE_PENDING', NULL, 0, NULL, ?, ?)",
                deviceIds, deviceIds.size(), (statement, deviceId) -> {
                    statement.setString(1, rotation.tenantId());
                    statement.setString(2, rotation.rotationId().toString());
                    statement.setString(3, deviceId);
                    statement.setTimestamp(4, Timestamp.from(rotation.createdAt()));
                    statement.setTimestamp(5, Timestamp.from(rotation.updatedAt()));
                });
        setActiveRotation(rotation.tenantId(), rotation.rotationId(), rotation.updatedAt());
    }

    public void setActiveRotation(String tenantId, UUID rotationId, Instant changedAt) {
        int updated = jdbc.update("UPDATE access_signing_key_rotation_scope SET active_rotation_id = ?, "
                        + "update_time = ? WHERE tenant_id = ?",
                rotationId == null ? null : rotationId.toString(), Timestamp.from(changedAt), tenantId);
        if (updated != 1) throw new IllegalStateException("Signing key rotation tenant lock is missing");
    }

    public void clearActiveRotation(String tenantId, UUID rotationId, Instant changedAt) {
        jdbc.update("UPDATE access_signing_key_rotation_scope SET active_rotation_id = NULL, update_time = ? "
                        + "WHERE tenant_id = ? AND active_rotation_id = ?",
                Timestamp.from(changedAt), tenantId, rotationId.toString());
    }

    public List<AccessSigningKeyRotationTarget> findTargets(String tenantId, UUID rotationId) {
        return jdbc.query("SELECT tenant_id, rotation_id, device_id, target_status, command_id, delivery_attempts, "
                        + "last_error_code FROM access_signing_key_rotation_target "
                        + "WHERE tenant_id = ? AND rotation_id = ? ORDER BY device_id",
                (resultSet, rowNumber) -> mapTarget(resultSet), tenantId, rotationId.toString());
    }

    public List<AccessSigningKeyRotationTarget> findTargetsForStatus(String tenantId, UUID rotationId,
            AccessSigningKeyRotationTarget.Status targetStatus) {
        return jdbc.query("SELECT tenant_id, rotation_id, device_id, target_status, command_id, delivery_attempts, "
                        + "last_error_code FROM access_signing_key_rotation_target "
                        + "WHERE tenant_id = ? AND rotation_id = ? AND target_status = ? ORDER BY device_id",
                (resultSet, rowNumber) -> mapTarget(resultSet), tenantId, rotationId.toString(), targetStatus.name());
    }

    public void recordCommand(AccessSigningKeyRotationTarget target, UUID commandId,
            AccessSigningKeyRotationTarget.Status submittedStatus, Instant changedAt) {
        int updated = jdbc.update("UPDATE access_signing_key_rotation_target SET target_status = ?, command_id = ?, "
                        + "last_error_code = NULL, update_time = ? WHERE tenant_id = ? AND rotation_id = ? "
                        + "AND device_id = ? AND target_status = ?",
                submittedStatus.name(), commandId.toString(), Timestamp.from(changedAt), target.tenantId(),
                target.rotationId().toString(), target.deviceId(), target.status().name());
        if (updated == 0) {
            AccessSigningKeyRotationTarget current = findTarget(target.tenantId(), target.rotationId(),
                    target.deviceId());
            if (current == null || !commandId.equals(current.commandId())) {
                throw new IllegalStateException("Signing key rotation command assignment changed concurrently");
            }
        }
    }

    public void setTargetStatus(AccessSigningKeyRotationTarget target,
            AccessSigningKeyRotationTarget.Status nextStatus, Instant changedAt) {
        int updated = jdbc.update("UPDATE access_signing_key_rotation_target SET target_status = ?, command_id = NULL, "
                        + "delivery_attempts = 0, last_error_code = NULL, update_time = ? "
                        + "WHERE tenant_id = ? AND rotation_id = ? AND device_id = ? AND target_status = ?",
                nextStatus.name(), Timestamp.from(changedAt), target.tenantId(), target.rotationId().toString(),
                target.deviceId(), target.status().name());
        if (updated == 0) {
            AccessSigningKeyRotationTarget current = findTarget(target.tenantId(), target.rotationId(),
                    target.deviceId());
            if (current == null || current.status() != nextStatus) {
                throw new IllegalStateException("Signing key rotation target changed concurrently");
            }
        }
    }

    public void transitionTargets(String tenantId, UUID rotationId, AccessSigningKeyRotationTarget.Status currentStatus,
            AccessSigningKeyRotationTarget.Status nextStatus, Instant changedAt) {
        jdbc.update("UPDATE access_signing_key_rotation_target SET target_status = ?, command_id = NULL, "
                        + "delivery_attempts = 0, last_error_code = NULL, update_time = ? "
                        + "WHERE tenant_id = ? AND rotation_id = ? AND target_status = ?",
                nextStatus.name(), Timestamp.from(changedAt), tenantId, rotationId.toString(), currentStatus.name());
    }

    public void cancelTargets(String tenantId, UUID rotationId, Instant changedAt) {
        jdbc.update("UPDATE access_signing_key_rotation_target SET target_status = 'CANCEL_PENDING', "
                        + "command_id = NULL, delivery_attempts = 0, last_error_code = NULL, update_time = ? "
                        + "WHERE tenant_id = ? AND rotation_id = ? AND target_status <> 'CANCELLED'",
                Timestamp.from(changedAt), tenantId, rotationId.toString());
    }

    public int retryTarget(AccessSigningKeyRotationTarget target, String errorCode, Instant changedAt) {
        return jdbc.update("UPDATE access_signing_key_rotation_target SET target_status = ?, command_id = NULL, "
                        + "delivery_attempts = delivery_attempts + 1, last_error_code = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND rotation_id = ? AND device_id = ? AND target_status = ? "
                        + "AND ((command_id IS NULL AND ? IS NULL) OR command_id = ?)",
                target.status().name().replace("_SUBMITTED", "_PENDING"), errorCode, Timestamp.from(changedAt),
                target.tenantId(), target.rotationId().toString(), target.deviceId(), target.status().name(),
                target.commandId() == null ? null : target.commandId().toString(),
                target.commandId() == null ? null : target.commandId().toString());
    }

    public int countTargets(String tenantId, UUID rotationId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM access_signing_key_rotation_target "
                + "WHERE tenant_id = ? AND rotation_id = ?", Integer.class, tenantId, rotationId.toString());
        return count == null ? 0 : count;
    }

    public int countTargets(String tenantId, UUID rotationId, AccessSigningKeyRotationTarget.Status status) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM access_signing_key_rotation_target "
                        + "WHERE tenant_id = ? AND rotation_id = ? AND target_status = ?",
                Integer.class, tenantId, rotationId.toString(), status.name());
        return count == null ? 0 : count;
    }

    public void updateRotation(AccessSigningKeyRotation rotation, AccessSigningKeyRotation.Status nextStatus,
            Instant timeoutAt, Instant retireAt, String failureCode, Instant changedAt) {
        int updated = jdbc.update("UPDATE access_signing_key_rotation SET rotation_status = ?, timeout_at = ?, retire_at = ?, "
                        + "failure_code = ?, update_time = ? WHERE tenant_id = ? AND rotation_id = ? "
                        + "AND rotation_status = ?",
                nextStatus.name(), Timestamp.from(timeoutAt), retireAt == null ? null : Timestamp.from(retireAt), failureCode,
                Timestamp.from(changedAt), rotation.tenantId(), rotation.rotationId().toString(),
                rotation.status().name());
        if (updated != 1) {
            AccessSigningKeyRotation current = find(rotation.tenantId(), rotation.rotationId());
            if (current == null || current.status() != nextStatus) {
                throw new IllegalStateException("Signing key rotation state changed concurrently");
            }
        }
    }

    public Instant findLatestSnapshotExpiryForKey(String tenantId, String keyId) {
        String pattern = "%\"keyId\":\"" + keyId + "\"%";
        Instant latest = null;
        latest = maximum(latest, expiry("SELECT MAX(expires_at) FROM access_policy_snapshot "
                + "WHERE tenant_id = ? AND payload_json LIKE ?", tenantId, pattern));
        latest = maximum(latest, expiry("SELECT MAX(expires_at) FROM access_credential_snapshot "
                + "WHERE tenant_id = ? AND key_id = ?", tenantId, keyId));
        latest = maximum(latest, expiry("SELECT MAX(expires_at) FROM access_consumption_snapshot "
                + "WHERE tenant_id = ? AND key_id = ?", tenantId, keyId));
        return maximum(latest, expiry("SELECT MAX(expires_at) FROM access_snapshot_delivery "
                + "WHERE tenant_id = ? AND signed_snapshot_json LIKE ?", tenantId, pattern));
    }

    private AccessSigningKeyRotationTarget findTarget(String tenantId, UUID rotationId, String deviceId) {
        List<AccessSigningKeyRotationTarget> rows = jdbc.query("SELECT tenant_id, rotation_id, device_id, "
                        + "target_status, command_id, delivery_attempts, last_error_code "
                        + "FROM access_signing_key_rotation_target WHERE tenant_id = ? AND rotation_id = ? "
                        + "AND device_id = ?",
                (resultSet, rowNumber) -> mapTarget(resultSet), tenantId, rotationId.toString(), deviceId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private Instant expiry(String sql, String tenantId, String secondParameter) {
        Timestamp value = jdbc.queryForObject(sql, Timestamp.class, tenantId, secondParameter);
        return value == null ? null : value.toInstant();
    }

    private static Instant maximum(Instant first, Instant second) {
        return first == null || second != null && second.isAfter(first) ? second : first;
    }

    private AccessSigningKeyRotation findOne(String sql, Object... parameters) {
        List<AccessSigningKeyRotation> rows = jdbc.query(sql,
                (resultSet, rowNumber) -> mapRotation(resultSet), parameters);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private static AccessSigningKeyRotation mapRotation(java.sql.ResultSet resultSet)
            throws java.sql.SQLException {
        return new AccessSigningKeyRotation(UUID.fromString(resultSet.getString("rotation_id")),
                resultSet.getString("tenant_id"), resultSet.getString("idempotency_key"),
                resultSet.getString("previous_key_id"), resultSet.getString("replacement_key_id"),
                resultSet.getString("replacement_public_key_x509_base64"),
                AccessSigningKeyRotation.Status.valueOf(resultSet.getString("rotation_status")),
                resultSet.getString("created_by"), resultSet.getTimestamp("timeout_at").toInstant(),
                resultSet.getTimestamp("retire_at") == null ? null : resultSet.getTimestamp("retire_at").toInstant(),
                resultSet.getString("failure_code"), resultSet.getTimestamp("create_time").toInstant(),
                resultSet.getTimestamp("update_time").toInstant());
    }

    private static AccessSigningKeyRotationTarget mapTarget(java.sql.ResultSet resultSet)
            throws java.sql.SQLException {
        return new AccessSigningKeyRotationTarget(resultSet.getString("tenant_id"),
                UUID.fromString(resultSet.getString("rotation_id")), resultSet.getString("device_id"),
                AccessSigningKeyRotationTarget.Status.valueOf(resultSet.getString("target_status")),
                resultSet.getString("command_id") == null ? null : UUID.fromString(resultSet.getString("command_id")),
                resultSet.getInt("delivery_attempts"), resultSet.getString("last_error_code"));
    }
}
