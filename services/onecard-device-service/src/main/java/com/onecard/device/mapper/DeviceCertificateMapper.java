package com.onecard.device.mapper;

import com.onecard.device.entity.DeviceRecord;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

@Repository
public class DeviceCertificateMapper {

    private final JdbcTemplate jdbc;

    public DeviceCertificateMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean fingerprintExists(String certificateFingerprint) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM device_certificate "
                        + "WHERE certificate_fingerprint = ?", Integer.class, certificateFingerprint);
        return count != null && count > 0;
    }

    public boolean fingerprintExistsForUpdate(String certificateFingerprint) {
        List<String> fingerprints = jdbc.query("SELECT certificate_fingerprint FROM device_certificate "
                        + "WHERE certificate_fingerprint = ? FOR UPDATE",
                (resultSet, rowNumber) -> resultSet.getString("certificate_fingerprint"), certificateFingerprint);
        return !fingerprints.isEmpty();
    }

    public boolean matchesForProtocol(String tenantId, String terminalId, String fingerprint, Instant now) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM device_registry r "
                        + "JOIN device_certificate c ON c.tenant_id = r.tenant_id AND c.terminal_id = r.terminal_id "
                        + "WHERE r.tenant_id = ? AND r.terminal_id = ? AND r.status = 'ACTIVE' "
                        + "AND c.certificate_fingerprint = ? AND c.certificate_not_after > ? "
                        + "AND ((c.lifecycle_status = 'CURRENT' AND r.certificate_fingerprint = c.certificate_fingerprint) "
                        + "OR (c.lifecycle_status = 'REPLACED' AND c.overlap_until > ?))",
                Integer.class, tenantId, terminalId, fingerprint, Timestamp.from(now), Timestamp.from(now));
        return count != null && count == 1;
    }

    public boolean matchesForActivation(String tenantId, String terminalId, String fingerprint, Instant now) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM device_registry r "
                        + "JOIN device_certificate c ON c.tenant_id = r.tenant_id AND c.terminal_id = r.terminal_id "
                        + "WHERE r.tenant_id = ? AND r.terminal_id = ? AND r.status IN ('REGISTERED', 'ACTIVE') "
                        + "AND r.certificate_fingerprint = ? AND c.certificate_fingerprint = ? "
                        + "AND c.lifecycle_status = 'CURRENT' AND c.certificate_not_after > ?",
                Integer.class, tenantId, terminalId, fingerprint, fingerprint, Timestamp.from(now));
        return count != null && count == 1;
    }

    public void insertCurrent(DeviceRecord device) {
        jdbc.update("INSERT INTO device_certificate (certificate_fingerprint, tenant_id, terminal_id, "
                        + "certificate_serial_number, certificate_not_after, lifecycle_status, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, 'CURRENT', ?, ?)",
                device.certificateFingerprint(), device.tenantId(), device.terminalId(),
                device.certificateSerialNumber(), Timestamp.from(device.certificateNotAfter()),
                Timestamp.from(device.updatedAt()), Timestamp.from(device.updatedAt()));
    }

    public int replaceCurrent(String tenantId, String terminalId, String certificateFingerprint,
            Instant overlapUntil, Instant updatedAt) {
        return jdbc.update("UPDATE device_certificate SET lifecycle_status = 'REPLACED', overlap_until = ?, "
                        + "update_time = ? "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND certificate_fingerprint = ? "
                        + "AND lifecycle_status = 'CURRENT'",
                Timestamp.from(overlapUntil), Timestamp.from(updatedAt), tenantId, terminalId, certificateFingerprint);
    }

    public void revokeAll(String tenantId, String terminalId, Instant updatedAt) {
        jdbc.update("UPDATE device_certificate SET lifecycle_status = 'REVOKED', update_time = ? "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND lifecycle_status <> 'REVOKED'",
                Timestamp.from(updatedAt), tenantId, terminalId);
    }
}
