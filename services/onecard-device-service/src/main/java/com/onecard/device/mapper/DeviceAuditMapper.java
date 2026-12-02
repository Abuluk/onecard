package com.onecard.device.mapper;

import com.onecard.device.entity.DeviceConnectionRecord;
import com.onecard.device.entity.DeviceAuditEventRecord;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Repository
public class DeviceAuditMapper {

    private static final RowMapper<DeviceAuditEventRecord> AUDIT_EVENT_ROW_MAPPER = (resultSet, rowNumber) ->
            new DeviceAuditEventRecord(UUID.fromString(resultSet.getString("audit_event_id")),
                    resultSet.getString("tenant_id"), resultSet.getString("terminal_id"),
                    resultSet.getString("actor_client_id"), resultSet.getString("action"),
                    resultSet.getString("outcome"), resultSet.getString("trace_id"), resultSet.getString("details"),
                    resultSet.getTimestamp("create_time").toInstant());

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

    public long countForDevice(String tenantId, String terminalId, String auditEventId, String traceId,
            String referenceId, String action, String outcome, Instant fromTime, Instant toTime) {
        SqlFilter filter = buildFilter(tenantId, terminalId, auditEventId, traceId, referenceId, action, outcome,
                fromTime, toTime);
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM device_audit_event" + filter.where(),
                Long.class, filter.parameters().toArray());
        return count == null ? 0 : count;
    }

    public List<DeviceAuditEventRecord> listForDevice(String tenantId, String terminalId, String auditEventId,
            String traceId, String referenceId, String action, String outcome, Instant fromTime, Instant toTime,
            int limit, long offset) {
        SqlFilter filter = buildFilter(tenantId, terminalId, auditEventId, traceId, referenceId, action, outcome,
                fromTime, toTime);
        List<Object> parameters = new ArrayList<>(filter.parameters());
        parameters.add(limit);
        parameters.add(offset);
        String sql = "SELECT audit_event_id, tenant_id, terminal_id, actor_client_id, action, outcome, trace_id, "
                + "details, create_time FROM device_audit_event" + filter.where()
                + " ORDER BY create_time DESC, audit_event_id DESC LIMIT ? OFFSET ?";
        return jdbc.query(sql, AUDIT_EVENT_ROW_MAPPER, parameters.toArray());
    }

    private static SqlFilter buildFilter(String tenantId, String terminalId, String auditEventId, String traceId,
            String referenceId, String action, String outcome, Instant fromTime, Instant toTime) {
        StringBuilder where = new StringBuilder(" WHERE tenant_id = ? AND terminal_id = ?");
        List<Object> parameters = new ArrayList<>();
        parameters.add(tenantId);
        parameters.add(terminalId);
        addCondition(where, parameters, "audit_event_id", auditEventId);
        addCondition(where, parameters, "trace_id", traceId);
        addCondition(where, parameters, "action", action);
        addCondition(where, parameters, "outcome", outcome);
        if (referenceId != null) {
            where.append(" AND (details LIKE ? ESCAPE '!' OR details LIKE ? ESCAPE '!' OR details LIKE ? ESCAPE '!')");
            parameters.add(referencePattern("messageId", referenceId));
            parameters.add(referencePattern("commandId", referenceId));
            parameters.add(referencePattern("eventId", referenceId));
        }
        if (fromTime != null) {
            where.append(" AND create_time >= ?");
            parameters.add(Timestamp.from(fromTime));
        }
        if (toTime != null) {
            where.append(" AND create_time < ?");
            parameters.add(Timestamp.from(toTime));
        }
        return new SqlFilter(where.toString(), parameters);
    }

    private static void addCondition(StringBuilder where, List<Object> parameters, String column, String value) {
        if (value == null) return;
        where.append(" AND ").append(column).append(" = ?");
        parameters.add(value);
    }

    private static String referencePattern(String key, String referenceId) {
        String escapedReferenceId = referenceId.replace("!", "!!").replace("%", "!%").replace("_", "!_");
        return "%\"" + key + "\":\"" + escapedReferenceId + "\"%";
    }

    private record SqlFilter(String where, List<Object> parameters) {
    }
}
