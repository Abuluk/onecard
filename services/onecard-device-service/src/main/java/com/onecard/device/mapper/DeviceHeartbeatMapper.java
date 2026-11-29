package com.onecard.device.mapper;

import com.onecard.device.entity.DeviceConnectionRecord;
import com.onecard.device.entity.DeviceHeartbeatRecord;
import com.onecard.device.vo.DeviceHeartbeatReceiptStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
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
                        + "protocol_version = ?, firmware_version = ?, last_heartbeat_at = ?, update_time = ? "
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
