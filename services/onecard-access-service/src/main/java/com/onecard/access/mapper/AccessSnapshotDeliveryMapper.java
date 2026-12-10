package com.onecard.access.mapper;

import com.onecard.access.entity.AccessSnapshotDelivery;
import com.onecard.access.entity.AccessSnapshotDeliveryStatus;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class AccessSnapshotDeliveryMapper {

    private static final String COLUMNS = "delivery_id, tenant_id, idempotency_key, request_hash, door_id, "
            + "device_id, scope_ref, snapshot_id, snapshot_version, snapshot_digest, signed_snapshot_json, "
            + "expires_at, delivery_status, device_command_id, device_command_version, delivery_attempts, "
            + "next_attempt_at, last_error_code, create_time, update_time";

    private final JdbcTemplate jdbc;

    public AccessSnapshotDeliveryMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public AccessSnapshotDelivery findByIdempotencyKeyForUpdate(String tenantId, String idempotencyKey) {
        return findOne("SELECT " + COLUMNS + " FROM access_snapshot_delivery "
                + "WHERE tenant_id = ? AND idempotency_key = ? FOR UPDATE", tenantId, idempotencyKey);
    }

    public DeliveryReservation reserveIdempotency(String tenantId, String idempotencyKey, String requestHash,
            Instant changedAt) {
        try {
            jdbc.update("INSERT INTO access_snapshot_delivery_idempotency (tenant_id, idempotency_key, "
                            + "request_hash, delivery_id, create_time, update_time) VALUES (?, ?, ?, NULL, ?, ?)",
                    tenantId, idempotencyKey, requestHash, Timestamp.from(changedAt), Timestamp.from(changedAt));
        } catch (DuplicateKeyException duplicate) {
            // The idempotency row serializes concurrent requests for the same tenant and key.
        }
        return jdbc.queryForObject("SELECT request_hash, delivery_id FROM access_snapshot_delivery_idempotency "
                        + "WHERE tenant_id = ? AND idempotency_key = ? FOR UPDATE",
                (resultSet, rowNumber) -> new DeliveryReservation(resultSet.getString("request_hash"),
                        resultSet.getString("delivery_id") == null ? null
                                : UUID.fromString(resultSet.getString("delivery_id"))),
                tenantId, idempotencyKey);
    }

    public void completeIdempotency(String tenantId, String idempotencyKey, UUID deliveryId, Instant changedAt) {
        int updated = jdbc.update("UPDATE access_snapshot_delivery_idempotency SET delivery_id = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND idempotency_key = ? AND delivery_id IS NULL",
                deliveryId.toString(), Timestamp.from(changedAt), tenantId, idempotencyKey);
        if (updated != 1) throw new IllegalStateException("Snapshot delivery idempotency reservation changed");
    }

    public AccessSnapshotDelivery findById(String tenantId, UUID deliveryId) {
        return findOne("SELECT " + COLUMNS + " FROM access_snapshot_delivery "
                + "WHERE tenant_id = ? AND delivery_id = ?", tenantId, deliveryId.toString());
    }

    public boolean insertPending(AccessSnapshotDelivery delivery) {
        try {
            jdbc.update("INSERT INTO access_snapshot_delivery (" + COLUMNS + ") "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    delivery.deliveryId().toString(), delivery.tenantId(), delivery.idempotencyKey(),
                    delivery.requestHash(), delivery.doorId(), delivery.deviceId(), delivery.scopeRef(),
                    delivery.snapshotId().toString(), delivery.snapshotVersion(), delivery.snapshotDigest(),
                    delivery.signedSnapshotJson(), Timestamp.from(delivery.expiresAt()), delivery.status().name(),
                    delivery.deviceCommandId() == null ? null : delivery.deviceCommandId().toString(),
                    delivery.deviceCommandVersion(), delivery.deliveryAttempts(),
                    Timestamp.from(delivery.nextAttemptAt()), delivery.lastErrorCode(),
                    Timestamp.from(delivery.createdAt()), Timestamp.from(delivery.updatedAt()));
            return true;
        } catch (DuplicateKeyException duplicate) {
            return false;
        }
    }

    public List<AccessSnapshotDelivery> findPendingForUpdate(Instant dueAt, int limit) {
        return jdbc.query("SELECT " + COLUMNS + " FROM access_snapshot_delivery "
                        + "WHERE (delivery_status = 'PENDING' AND next_attempt_at <= ?) "
                        + "OR (delivery_status = 'DISPATCHING' AND update_time <= ?) "
                        + "ORDER BY next_attempt_at, create_time LIMIT ? FOR UPDATE",
                (resultSet, rowNumber) -> map(resultSet), Timestamp.from(dueAt),
                Timestamp.from(dueAt.minusSeconds(60)), limit);
    }

    public int markDispatching(UUID deliveryId, Instant changedAt) {
        return jdbc.update("UPDATE access_snapshot_delivery SET delivery_status = 'DISPATCHING', "
                        + "delivery_attempts = delivery_attempts + 1, update_time = ? "
                        + "WHERE delivery_id = ? AND (delivery_status = 'PENDING' OR delivery_status = 'DISPATCHING')",
                Timestamp.from(changedAt), deliveryId.toString());
    }

    public int markSubmitted(UUID deliveryId, UUID commandId, long commandVersion, Instant changedAt) {
        return jdbc.update("UPDATE access_snapshot_delivery SET delivery_status = 'SUBMITTED', device_command_id = ?, "
                        + "device_command_version = ?, last_error_code = NULL, update_time = ? "
                        + "WHERE delivery_id = ? AND delivery_status = 'DISPATCHING'",
                commandId.toString(), commandVersion, Timestamp.from(changedAt), deliveryId.toString());
    }

    public int markPending(UUID deliveryId, Instant nextAttemptAt, String errorCode, Instant changedAt) {
        return jdbc.update("UPDATE access_snapshot_delivery SET delivery_status = 'PENDING', next_attempt_at = ?, "
                        + "last_error_code = ?, update_time = ? WHERE delivery_id = ? "
                        + "AND delivery_status = 'DISPATCHING'",
                Timestamp.from(nextAttemptAt), errorCode, Timestamp.from(changedAt), deliveryId.toString());
    }

    public int markFailed(UUID deliveryId, String errorCode, Instant changedAt) {
        return jdbc.update("UPDATE access_snapshot_delivery SET delivery_status = 'FAILED', last_error_code = ?, "
                        + "update_time = ? WHERE delivery_id = ? "
                        + "AND (delivery_status = 'PENDING' OR delivery_status = 'DISPATCHING')",
                errorCode, Timestamp.from(changedAt), deliveryId.toString());
    }

    public List<AccessSnapshotDelivery> findSubmitted(int limit) {
        return jdbc.query("SELECT " + COLUMNS + " FROM access_snapshot_delivery "
                        + "WHERE delivery_status = 'SUBMITTED' "
                        + "ORDER BY update_time LIMIT ?",
                (resultSet, rowNumber) -> map(resultSet), limit);
    }

    public int markStatus(UUID deliveryId, AccessSnapshotDeliveryStatus status, String errorCode, Instant changedAt) {
        if (status != AccessSnapshotDeliveryStatus.APPLIED && status != AccessSnapshotDeliveryStatus.REJECTED
                && status != AccessSnapshotDeliveryStatus.FAILED) {
            throw new IllegalArgumentException("Only terminal device states can complete snapshot delivery");
        }
        return jdbc.update("UPDATE access_snapshot_delivery SET delivery_status = ?, last_error_code = ?, "
                        + "update_time = ? "
                        + "WHERE delivery_id = ? AND delivery_status = 'SUBMITTED'",
                status.name(), errorCode, Timestamp.from(changedAt), deliveryId.toString());
    }

    private AccessSnapshotDelivery findOne(String sql, Object... parameters) {
        List<AccessSnapshotDelivery> rows = jdbc.query(sql, (resultSet, rowNumber) -> map(resultSet), parameters);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private static AccessSnapshotDelivery map(java.sql.ResultSet resultSet) throws java.sql.SQLException {
        return new AccessSnapshotDelivery(UUID.fromString(resultSet.getString("delivery_id")),
                resultSet.getString("tenant_id"), resultSet.getString("idempotency_key"),
                resultSet.getString("request_hash"), resultSet.getString("door_id"),
                resultSet.getString("device_id"), resultSet.getString("scope_ref"),
                UUID.fromString(resultSet.getString("snapshot_id")), resultSet.getLong("snapshot_version"),
                resultSet.getString("snapshot_digest"), resultSet.getString("signed_snapshot_json"),
                resultSet.getTimestamp("expires_at").toInstant(),
                AccessSnapshotDeliveryStatus.valueOf(resultSet.getString("delivery_status")),
                resultSet.getString("device_command_id") == null ? null
                        : UUID.fromString(resultSet.getString("device_command_id")),
                resultSet.getObject("device_command_version", Long.class),
                resultSet.getInt("delivery_attempts"), resultSet.getTimestamp("next_attempt_at").toInstant(),
                resultSet.getString("last_error_code"), resultSet.getTimestamp("create_time").toInstant(),
                resultSet.getTimestamp("update_time").toInstant());
    }

    public record DeliveryReservation(String requestHash, UUID deliveryId) {
    }
}
