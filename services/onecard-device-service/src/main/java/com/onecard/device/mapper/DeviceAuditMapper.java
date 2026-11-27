package com.onecard.device.mapper;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public class DeviceAuditMapper {

    private final JdbcTemplate jdbc;

    public DeviceAuditMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void append(String tenantId, String terminalId, String actorClientId, String action, String outcome,
            String traceId, String details) {
        jdbc.update("INSERT INTO device_audit_event (audit_event_id, tenant_id, terminal_id, actor_client_id, "
                        + "action, outcome, trace_id, details) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID().toString(), tenantId, terminalId, actorClientId, action, outcome, traceId, details);
    }
}
