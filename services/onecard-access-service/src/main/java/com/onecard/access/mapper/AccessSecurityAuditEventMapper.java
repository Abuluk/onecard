package com.onecard.access.mapper;

import com.onecard.access.dto.AccessAuditEventQuery;
import com.onecard.access.entity.AccessAuditEventType;
import com.onecard.access.entity.AccessSecurityAuditEvent;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

@Repository
public class AccessSecurityAuditEventMapper {

    private final JdbcTemplate jdbc;

    public AccessSecurityAuditEventMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Acceptance append(AccessSecurityAuditEvent event) {
        try {
            jdbc.update("INSERT INTO access_security_audit_event (tenant_id, event_id, source_id, actor_id, "
                            + "event_type, outcome, door_id, scope_ref, subject_ref, snapshot_version, reason_code, "
                            + "credential_ref, used_at, occurred_at, received_at, payload_hash, event_hash) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    event.tenantId(), event.eventId(), event.sourceId(), event.actorId(), event.eventType().name(),
                    event.outcome(), event.doorId(), event.scopeRef(), event.subjectRef(), event.snapshotVersion(),
                    event.reasonCode(), event.credentialRef(), event.usedAt() == null ? null
                            : Timestamp.from(event.usedAt()),
                    Timestamp.from(event.occurredAt()), Timestamp.from(event.receivedAt()), event.payloadHash(),
                    event.eventHash());
            return Acceptance.ACCEPTED;
        } catch (DuplicateKeyException duplicate) {
            StoredEvent existing = find(event.tenantId(), event.eventId());
            if (existing == null) return Acceptance.CONFLICT;
            return existing.eventHash().equals(event.eventHash()) && existing.payloadHash().equals(event.payloadHash())
                    ? Acceptance.DUPLICATE : Acceptance.CONFLICT;
        }
    }

    public long count(String tenantId, AccessAuditEventQuery query) {
        QueryFilter filter = filter(tenantId, query);
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM access_security_audit_event" + filter.where(),
                Long.class, filter.parameters().toArray());
        return count == null ? 0 : count;
    }

    public List<AccessSecurityAuditEvent> search(String tenantId, AccessAuditEventQuery query, int offset) {
        QueryFilter filter = filter(tenantId, query);
        List<Object> parameters = new ArrayList<>(filter.parameters());
        parameters.add(query.size());
        parameters.add(offset);
        return jdbc.query("SELECT tenant_id, event_id, source_id, actor_id, event_type, outcome, door_id, scope_ref, "
                        + "subject_ref, snapshot_version, reason_code, credential_ref, used_at, occurred_at, "
                        + "received_at, payload_hash, event_hash "
                        + "FROM access_security_audit_event" + filter.where()
                        + " ORDER BY occurred_at, event_id LIMIT ? OFFSET ?",
                (resultSet, rowNumber) -> new AccessSecurityAuditEvent(resultSet.getString("tenant_id"),
                        resultSet.getString("event_id"), resultSet.getString("source_id"),
                        resultSet.getString("actor_id"),
                        AccessAuditEventType.valueOf(resultSet.getString("event_type")),
                        resultSet.getString("outcome"), resultSet.getString("door_id"),
                        resultSet.getString("scope_ref"), resultSet.getString("subject_ref"),
                        resultSet.getObject("snapshot_version", Long.class), resultSet.getString("reason_code"),
                        resultSet.getString("credential_ref"), resultSet.getTimestamp("used_at") == null ? null
                                : resultSet.getTimestamp("used_at").toInstant(),
                        resultSet.getTimestamp("occurred_at").toInstant(),
                        resultSet.getTimestamp("received_at").toInstant(), resultSet.getString("payload_hash"),
                        resultSet.getString("event_hash")), parameters.toArray());
    }

    private StoredEvent find(String tenantId, String eventId) {
        List<StoredEvent> rows = jdbc.query("SELECT payload_hash, event_hash FROM access_security_audit_event "
                        + "WHERE tenant_id = ? AND event_id = ?",
                (resultSet, rowNumber) -> new StoredEvent(resultSet.getString("payload_hash"),
                        resultSet.getString("event_hash")), tenantId, eventId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private static QueryFilter filter(String tenantId, AccessAuditEventQuery query) {
        StringBuilder where = new StringBuilder(" WHERE tenant_id = ? AND occurred_at >= ? AND occurred_at < ?");
        List<Object> parameters = new ArrayList<>(List.of(tenantId, Timestamp.from(query.occurredFrom()),
                Timestamp.from(query.occurredTo())));
        if (query.eventType() != null) {
            where.append(" AND event_type = ?");
            parameters.add(query.eventType().name());
        }
        if (query.doorId() != null && !query.doorId().isBlank()) {
            where.append(" AND door_id = ?");
            parameters.add(query.doorId());
        }
        if (query.scopeRef() != null && !query.scopeRef().isBlank()) {
            where.append(" AND scope_ref = ?");
            parameters.add(query.scopeRef());
        }
        if (query.subjectRef() != null && !query.subjectRef().isBlank()) {
            where.append(" AND subject_ref = ?");
            parameters.add(query.subjectRef());
        }
        return new QueryFilter(where.toString(), List.copyOf(parameters));
    }

    public enum Acceptance {
        ACCEPTED,
        DUPLICATE,
        CONFLICT
    }

    private record StoredEvent(String payloadHash, String eventHash) {
    }

    private record QueryFilter(String where, List<Object> parameters) {
    }
}
