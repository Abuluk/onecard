package com.onecard.access.mapper;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class PersonnelAccessEventMapper {

    private final JdbcTemplate jdbc;

    public PersonnelAccessEventMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long lockCursor(String tenantId, String sourceSystem, String personId, Instant changedAt) {
        try {
            jdbc.update("INSERT INTO access_personnel_event_cursor (tenant_id, source_system, person_id, "
                            + "last_revision, create_time, update_time) VALUES (?, ?, ?, 0, ?, ?)",
                    tenantId, sourceSystem, personId, Timestamp.from(changedAt), Timestamp.from(changedAt));
        } catch (DuplicateKeyException duplicate) {
            // The cursor row serializes revisions for one person.
        }
        return jdbc.queryForObject("SELECT last_revision FROM access_personnel_event_cursor WHERE tenant_id = ? "
                        + "AND source_system = ? AND person_id = ? FOR UPDATE", Long.class,
                tenantId, sourceSystem, personId);
    }

    public StoredEvent findEvent(String tenantId, UUID eventId) {
        List<StoredEvent> events = jdbc.query("SELECT person_id, payload_digest, source_revision "
                        + "FROM access_personnel_event_inbox "
                        + "WHERE tenant_id = ? AND event_id = ?",
                (resultSet, rowNumber) -> new StoredEvent(resultSet.getString("person_id"),
                        resultSet.getString("payload_digest"), resultSet.getLong("source_revision")),
                tenantId, eventId.toString());
        return events.isEmpty() ? null : events.getFirst();
    }

    public void recordApplied(String tenantId, String sourceSystem, String personId, UUID eventId,
            long sourceRevision, String payloadDigest, long previousRevision, Instant acceptedAt) {
        jdbc.update("INSERT INTO access_personnel_event_inbox (tenant_id, event_id, source_system, person_id, "
                        + "source_revision, payload_digest, accepted_at, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                tenantId, eventId.toString(), sourceSystem, personId, sourceRevision, payloadDigest,
                Timestamp.from(acceptedAt), Timestamp.from(acceptedAt), Timestamp.from(acceptedAt));
        int updated = jdbc.update("UPDATE access_personnel_event_cursor SET last_revision = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND source_system = ? AND person_id = ? AND last_revision = ?",
                sourceRevision, Timestamp.from(acceptedAt), tenantId, sourceSystem, personId, previousRevision);
        if (updated != 1) throw new IllegalStateException("Personnel event cursor changed during synchronization");
    }

    public record StoredEvent(String personId, String payloadDigest, long sourceRevision) {
    }
}
