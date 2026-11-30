package com.onecard.device.mapper;

import com.onecard.device.entity.DeviceConnectionRecord;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.time.Instant;
import java.util.List;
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

    public void appendConnectionTimeouts(List<DeviceConnectionRecord> connections, Instant auditedAt) {
        if (connections.isEmpty()) return;
        jdbc.batchUpdate("INSERT INTO device_audit_event (audit_event_id, tenant_id, terminal_id, actor_client_id, "
                        + "action, outcome, trace_id, details) VALUES (?, ?, ?, 'device', 'DEVICE_DISCONNECTED', "
                        + "'OFFLINE', ?, ?)",
                connections, connections.size(), (statement, connection) -> {
                    statement.setString(1, UUID.randomUUID().toString());
                    statement.setString(2, connection.tenantId());
                    statement.setString(3, connection.terminalId());
                    statement.setNull(4, Types.CHAR);
                    statement.setString(5, "{\"messageId\":\"" + connection.lastMessageId()
                            + "\",\"localSeqNo\":" + connection.lastLocalSeqNo()
                            + ",\"lastHeartbeatAt\":\"" + connection.lastHeartbeatAt()
                            + "\",\"auditedAt\":\"" + auditedAt + "\"}");
                });
    }
}
