package com.onecard.device.mapper;

import com.onecard.device.entity.DeviceConnectionRecord;
import com.onecard.device.entity.DeviceHeartbeatRecord;
import com.onecard.device.vo.DeviceHeartbeatReceiptStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Repository
public class DeviceHeartbeatMapper {

    private static final String HEARTBEAT_COLUMNS = "tenant_id, terminal_id, message_id, local_seq_no, "
            + "payload_digest, schema_version, protocol_version, firmware_version, issued_at, received_at, receipt_status";
    private static final String CONNECTION_COLUMNS = "tenant_id, terminal_id, last_message_id, last_local_seq_no, "
            + "protocol_version, firmware_version, last_heartbeat_at";

    private final JdbcTemplate jdbc;

    public DeviceHeartbeatMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public DeviceHeartbeatRecord findByMessage(String tenantId, String terminalId, UUID messageId) {
        return findHeartbeat("SELECT " + HEARTBEAT_COLUMNS + " FROM device_heartbeat "
                + "WHERE tenant_id = ? AND terminal_id = ? AND message_id = ?",
                tenantId, terminalId, messageId.toString());
    }

    public DeviceHeartbeatRecord findBySequence(String tenantId, String terminalId, long localSeqNo) {
        return findHeartbeat("SELECT " + HEARTBEAT_COLUMNS + " FROM device_heartbeat "
                + "WHERE tenant_id = ? AND terminal_id = ? AND local_seq_no = ?",
                tenantId, terminalId, localSeqNo);
    }

    public DeviceConnectionRecord findConnectionForUpdate(String tenantId, String terminalId) {
        return findConnection("SELECT " + CONNECTION_COLUMNS + " FROM device_connection_state "
                + "WHERE tenant_id = ? AND terminal_id = ? FOR UPDATE", tenantId, terminalId);
    }

    public DeviceConnectionRecord findConnection(String tenantId, String terminalId) {
        return findConnection("SELECT " + CONNECTION_COLUMNS + " FROM device_connection_state "
                + "WHERE tenant_id = ? AND terminal_id = ?", tenantId, terminalId);
    }

    public long countOnlineConnections(Instant cutoff) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM device_connection_state c "
                + "JOIN device_registry d ON d.tenant_id = c.tenant_id AND d.terminal_id = c.terminal_id "
                + "WHERE d.status = 'ACTIVE' AND c.last_heartbeat_at >= ?", Long.class,
                Timestamp.from(cutoff));
        return count == null ? 0 : count;
    }

    public List<DeviceConnectionRecord> findExpiredConnections(Instant cutoff, int limit) {
        // Lock only connection rows so monitor scans serialize with heartbeat updates without locking registry rows.
        return jdbc.query("SELECT c.tenant_id, c.terminal_id, c.last_message_id, c.last_local_seq_no, "
                        + "c.protocol_version, c.firmware_version, c.last_heartbeat_at "
                        + "FROM device_connection_state c "
                        + "WHERE EXISTS (SELECT 1 FROM device_registry d WHERE d.tenant_id = c.tenant_id "
                        + "AND d.terminal_id = c.terminal_id AND d.status = 'ACTIVE') "
                        + "AND c.last_heartbeat_at <= ? "
                        + "AND (c.offline_audited_for IS NULL OR c.offline_audited_for <> c.last_heartbeat_at) "
                        + "ORDER BY c.last_heartbeat_at, c.tenant_id, c.terminal_id LIMIT ? FOR UPDATE",
                (resultSet, rowNumber) -> new DeviceConnectionRecord(resultSet.getString("tenant_id"),
                        resultSet.getString("terminal_id"), UUID.fromString(resultSet.getString("last_message_id")),
                        resultSet.getLong("last_local_seq_no"), resultSet.getString("protocol_version"),
                        resultSet.getString("firmware_version"), resultSet.getTimestamp("last_heartbeat_at").toInstant()),
                Timestamp.from(cutoff), limit);
    }

    public List<DeviceConnectionRecord> markOfflineAudited(List<DeviceConnectionRecord> candidates, Instant auditedAt) {
        if (candidates.isEmpty()) return List.of();
        String sql = "UPDATE device_connection_state SET offline_audited_for = ?, "
                        + "update_time = ? WHERE tenant_id = ? AND terminal_id = ? AND last_message_id = ? "
                        + "AND last_local_seq_no = ? AND last_heartbeat_at = ? "
                        + "AND (offline_audited_for IS NULL OR offline_audited_for <> last_heartbeat_at)";
        List<Object[]> batchArguments = candidates.stream()
                .map(connection -> new Object[] {Timestamp.from(connection.lastHeartbeatAt()), Timestamp.from(auditedAt),
                        connection.tenantId(), connection.terminalId(), connection.lastMessageId().toString(),
                        connection.lastLocalSeqNo(), Timestamp.from(connection.lastHeartbeatAt())})
                .toList();
        int[] updateCounts = jdbc.batchUpdate(sql, batchArguments);
        List<DeviceConnectionRecord> updated = new ArrayList<>();
        for (int index = 0; index < updateCounts.length; index++) {
            if (updateCounts[index] == Statement.EXECUTE_FAILED) {
                throw new IllegalStateException("Device connection timeout update failed");
            }
            if (updateCounts[index] == Statement.SUCCESS_NO_INFO || updateCounts[index] > 0) {
                updated.add(candidates.get(index));
            }
        }
        return List.copyOf(updated);
    }

    public void insertHeartbeat(DeviceHeartbeatRecord heartbeat) {
        jdbc.update("INSERT INTO device_heartbeat (tenant_id, terminal_id, message_id, local_seq_no, payload_digest, "
                        + "schema_version, protocol_version, firmware_version, issued_at, received_at, receipt_status, "
                        + "create_time, update_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                heartbeat.tenantId(), heartbeat.terminalId(), heartbeat.messageId().toString(), heartbeat.localSeqNo(),
                heartbeat.payloadDigest(), heartbeat.schemaVersion(), heartbeat.protocolVersion(),
                heartbeat.firmwareVersion(), Timestamp.from(heartbeat.issuedAt()),
                Timestamp.from(heartbeat.receivedAt()), heartbeat.receiptStatus().name(),
                Timestamp.from(heartbeat.receivedAt()), Timestamp.from(heartbeat.receivedAt()));
    }

    public void insertConnection(DeviceConnectionRecord connection, Instant updatedAt) {
        jdbc.update("INSERT INTO device_connection_state (tenant_id, terminal_id, last_message_id, last_local_seq_no, "
                        + "protocol_version, firmware_version, last_heartbeat_at, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                connection.tenantId(), connection.terminalId(), connection.lastMessageId().toString(),
                connection.lastLocalSeqNo(), connection.protocolVersion(), connection.firmwareVersion(),
                Timestamp.from(connection.lastHeartbeatAt()), Timestamp.from(updatedAt), Timestamp.from(updatedAt));
    }

    public void updateConnection(DeviceConnectionRecord connection, Instant updatedAt) {
        jdbc.update("UPDATE device_connection_state SET last_message_id = ?, last_local_seq_no = ?, "
                        + "protocol_version = ?, firmware_version = ?, last_heartbeat_at = ?, "
                        + "offline_audited_for = NULL, update_time = ? "
                        + "WHERE tenant_id = ? AND terminal_id = ?",
                connection.lastMessageId().toString(), connection.lastLocalSeqNo(), connection.protocolVersion(),
                connection.firmwareVersion(), Timestamp.from(connection.lastHeartbeatAt()), Timestamp.from(updatedAt),
                connection.tenantId(), connection.terminalId());
    }

    private DeviceHeartbeatRecord findHeartbeat(String sql, Object... arguments) {
        List<DeviceHeartbeatRecord> records = jdbc.query(sql, (resultSet, rowNumber) -> new DeviceHeartbeatRecord(
                resultSet.getString("tenant_id"), resultSet.getString("terminal_id"),
                UUID.fromString(resultSet.getString("message_id")), resultSet.getLong("local_seq_no"),
                resultSet.getString("payload_digest"), resultSet.getInt("schema_version"),
                resultSet.getString("protocol_version"), resultSet.getString("firmware_version"),
                resultSet.getTimestamp("issued_at").toInstant(), resultSet.getTimestamp("received_at").toInstant(),
                DeviceHeartbeatReceiptStatus.valueOf(resultSet.getString("receipt_status"))), arguments);
        return records.isEmpty() ? null : records.getFirst();
    }

    private DeviceConnectionRecord findConnection(String sql, Object... arguments) {
        List<DeviceConnectionRecord> records = jdbc.query(sql, (resultSet, rowNumber) -> new DeviceConnectionRecord(
                resultSet.getString("tenant_id"), resultSet.getString("terminal_id"),
                UUID.fromString(resultSet.getString("last_message_id")), resultSet.getLong("last_local_seq_no"),
                resultSet.getString("protocol_version"), resultSet.getString("firmware_version"),
                resultSet.getTimestamp("last_heartbeat_at").toInstant()), arguments);
        return records.isEmpty() ? null : records.getFirst();
    }
}
