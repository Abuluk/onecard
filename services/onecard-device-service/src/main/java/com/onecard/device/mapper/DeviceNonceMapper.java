package com.onecard.device.mapper;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;

@Repository
public class DeviceNonceMapper {

    private final JdbcTemplate jdbc;

    public DeviceNonceMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean record(String tenantId, String terminalId, String nonce, Instant now, Instant expiresAt) {
        jdbc.update("DELETE FROM device_nonce WHERE tenant_id = ? AND terminal_id = ? AND expires_at <= ?",
                tenantId, terminalId, Timestamp.from(now));
        try {
            jdbc.update("INSERT INTO device_nonce (tenant_id, terminal_id, nonce, expires_at, create_time, update_time) "
                            + "VALUES (?, ?, ?, ?, ?, ?)",
                    tenantId, terminalId, nonce, Timestamp.from(expiresAt), Timestamp.from(now), Timestamp.from(now));
            return true;
        } catch (DuplicateKeyException duplicate) {
            return false;
        }
    }
}
