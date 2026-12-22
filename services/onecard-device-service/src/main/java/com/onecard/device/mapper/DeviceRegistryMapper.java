package com.onecard.device.mapper;

import com.onecard.device.api.dto.DeviceProtocol;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.api.dto.DeviceType;
import com.onecard.device.entity.DeviceRecord;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import com.onecard.device.dto.DeviceRegistryQuery;

@Repository
public class DeviceRegistryMapper {

    private static final String DEVICE_COLUMNS = "tenant_id, terminal_id, device_type, protocol, "
            + "certificate_fingerprint, certificate_serial_number, certificate_not_after, status, "
            + "create_time, update_time";

    private final JdbcTemplate jdbc;

    public DeviceRegistryMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public DeviceRecord find(String tenantId, String terminalId) {
        return queryDevice("SELECT " + DEVICE_COLUMNS
                + " FROM device_registry WHERE tenant_id = ? AND terminal_id = ?", tenantId, terminalId);
    }

    public DeviceRecord findForUpdate(String tenantId, String terminalId) {
        return queryDevice("SELECT " + DEVICE_COLUMNS
                + " FROM device_registry WHERE tenant_id = ? AND terminal_id = ? FOR UPDATE", tenantId, terminalId);
    }

    public List<DeviceRecord> findPage(String tenantId, DeviceRegistryQuery query) {
        StringBuilder sql = new StringBuilder("SELECT " + DEVICE_COLUMNS + " FROM device_registry WHERE tenant_id = ?");
        List<Object> parameters = new java.util.ArrayList<>();
        parameters.add(tenantId);
        if (query.search() != null && !query.search().isBlank()) {
            sql.append(" AND LOWER(terminal_id) LIKE ?");
            parameters.add("%" + query.search().trim().toLowerCase(java.util.Locale.ROOT) + "%");
        }
        if (query.deviceType() != null) { sql.append(" AND device_type = ?"); parameters.add(query.deviceType().name()); }
        if (query.status() != null) { sql.append(" AND status = ?"); parameters.add(query.status().name()); }
        sql.append(" ORDER BY terminal_id LIMIT ? OFFSET ?");
        parameters.add(query.size()); parameters.add((long) query.page() * query.size());
        return jdbc.query(sql.toString(), (rs, row) -> new DeviceRecord(rs.getString("tenant_id"),
                rs.getString("terminal_id"), DeviceType.valueOf(rs.getString("device_type")),
                DeviceProtocol.valueOf(rs.getString("protocol")), rs.getString("certificate_fingerprint"),
                rs.getString("certificate_serial_number"), rs.getTimestamp("certificate_not_after").toInstant(),
                DeviceStatus.valueOf(rs.getString("status")), rs.getTimestamp("create_time").toInstant(),
                rs.getTimestamp("update_time").toInstant()), parameters.toArray());
    }

    public long count(String tenantId, DeviceRegistryQuery query) {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM device_registry WHERE tenant_id = ?");
        List<Object> parameters = new java.util.ArrayList<>(); parameters.add(tenantId);
        if (query.search() != null && !query.search().isBlank()) { sql.append(" AND LOWER(terminal_id) LIKE ?"); parameters.add("%" + query.search().trim().toLowerCase(java.util.Locale.ROOT) + "%"); }
        if (query.deviceType() != null) { sql.append(" AND device_type = ?"); parameters.add(query.deviceType().name()); }
        if (query.status() != null) { sql.append(" AND status = ?"); parameters.add(query.status().name()); }
        Long count = jdbc.queryForObject(sql.toString(), Long.class, parameters.toArray());
        return count == null ? 0 : count;
    }

    private DeviceRecord queryDevice(String sql, String tenantId, String terminalId) {
        List<DeviceRecord> records = jdbc.query(sql,
                (resultSet, rowNumber) -> new DeviceRecord(
                        resultSet.getString("tenant_id"),
                        resultSet.getString("terminal_id"),
                        DeviceType.valueOf(resultSet.getString("device_type")),
                        DeviceProtocol.valueOf(resultSet.getString("protocol")),
                        resultSet.getString("certificate_fingerprint"),
                        resultSet.getString("certificate_serial_number"),
                        resultSet.getTimestamp("certificate_not_after").toInstant(),
                        DeviceStatus.valueOf(resultSet.getString("status")),
                        resultSet.getTimestamp("create_time").toInstant(),
                        resultSet.getTimestamp("update_time").toInstant()),
                tenantId, terminalId);
        return records.isEmpty() ? null : records.getFirst();
    }

    public void insert(DeviceRecord device) {
        Instant registeredAt = device.registeredAt();
        jdbc.update("INSERT INTO device_registry (tenant_id, terminal_id, device_type, protocol, "
                        + "certificate_fingerprint, certificate_serial_number, certificate_not_after, status, "
                        + "create_time, update_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                device.tenantId(), device.terminalId(), device.deviceType().name(), device.protocol().name(),
                device.certificateFingerprint(), device.certificateSerialNumber(),
                Timestamp.from(device.certificateNotAfter()), device.status().name(), Timestamp.from(registeredAt),
                Timestamp.from(registeredAt));
    }

    public void updateStatus(String tenantId, String terminalId, DeviceStatus status, Instant updatedAt) {
        jdbc.update("UPDATE device_registry SET status = ?, update_time = ? WHERE tenant_id = ? AND terminal_id = ?",
                status.name(), Timestamp.from(updatedAt), tenantId, terminalId);
    }

    public void updateCertificate(String tenantId, String terminalId, String certificateFingerprint,
            String certificateSerialNumber, Instant certificateNotAfter, DeviceStatus status, Instant updatedAt) {
        jdbc.update("UPDATE device_registry SET certificate_fingerprint = ?, certificate_serial_number = ?, "
                        + "certificate_not_after = ?, status = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND terminal_id = ?",
                certificateFingerprint, certificateSerialNumber, Timestamp.from(certificateNotAfter), status.name(),
                Timestamp.from(updatedAt), tenantId, terminalId);
    }
}
