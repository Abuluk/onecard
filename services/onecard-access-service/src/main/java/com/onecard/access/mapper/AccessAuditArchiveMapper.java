package com.onecard.access.mapper;

import com.onecard.access.entity.AccessAuditArchive;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Repository
public class AccessAuditArchiveMapper {

    private static final String ARCHIVE_COLUMNS = "archive_id, tenant_id, requested_by, range_start, range_end, record_count, "
            + "content_digest, object_key, object_version_id, retain_until, create_time";

    private final JdbcTemplate jdbc;

    public AccessAuditArchiveMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public RetentionPolicy findRetentionPolicy(Instant at) {
        List<RetentionPolicy> policies = jdbc.query("SELECT online_retention_days, archive_retention_days, "
                        + "archive_mode FROM access_audit_retention_policy WHERE effective_at <= ? "
                        + "ORDER BY effective_at DESC, policy_version DESC, policy_id LIMIT 1",
                (resultSet, rowNumber) -> new RetentionPolicy(resultSet.getInt("online_retention_days"),
                        resultSet.getInt("archive_retention_days"), resultSet.getString("archive_mode")),
                Timestamp.from(at));
        return policies.isEmpty() ? null : policies.getFirst();
    }

    public List<Map<String, Object>> findSecurityEvents(String tenantId, Instant from, Instant to, int limit) {
        return findRows("SELECT tenant_id, event_id, source_id, actor_id, event_type, outcome, door_id, scope_ref, "
                        + "subject_ref, snapshot_version, reason_code, credential_ref, used_at, occurred_at, received_at, "
                        + "payload_hash, event_hash FROM access_security_audit_event WHERE tenant_id = ? "
                        + "AND occurred_at >= ? AND occurred_at < ? ORDER BY occurred_at, event_id LIMIT ?",
                tenantId, from, to, limit);
    }

    public List<Map<String, Object>> findPolicyEvents(String tenantId, Instant from, Instant to, int limit) {
        return findRows("SELECT tenant_id, event_id, door_type, security_zone, event_sequence, policy_version, "
                        + "event_type, actor_id, occurred_at, payload_hash, previous_hash, event_hash, event_payload "
                        + "FROM access_door_policy_audit_event WHERE tenant_id = ? AND occurred_at >= ? "
                        + "AND occurred_at < ? ORDER BY occurred_at, event_id LIMIT ?",
                tenantId, from, to, limit);
    }

    public List<Map<String, Object>> findDeliveryEvents(String tenantId, Instant from, Instant to, int limit) {
        return findRows("SELECT event_id, tenant_id, door_id, delivery_id, event_sequence, event_source, actor_ref, "
                        + "event_type, occurred_at, event_payload_json, payload_hash, previous_hash, event_hash "
                        + "FROM access_snapshot_delivery_audit WHERE tenant_id = ? AND occurred_at >= ? "
                        + "AND occurred_at < ? ORDER BY occurred_at, event_id LIMIT ?",
                tenantId, from, to, limit);
    }

    public AccessAuditArchive findByRange(String tenantId, Instant from, Instant to) {
        List<AccessAuditArchive> archives = jdbc.query("SELECT " + ARCHIVE_COLUMNS + " FROM access_audit_archive "
                        + "WHERE tenant_id = ? AND range_start = ? AND range_end = ?",
                (resultSet, rowNumber) -> mapArchive(resultSet), tenantId, Timestamp.from(from), Timestamp.from(to));
        return archives.isEmpty() ? null : archives.getFirst();
    }

    public AccessAuditArchive findById(String tenantId, UUID archiveId) {
        List<AccessAuditArchive> archives = jdbc.query("SELECT " + ARCHIVE_COLUMNS + " FROM access_audit_archive "
                        + "WHERE tenant_id = ? AND archive_id = ?",
                (resultSet, rowNumber) -> mapArchive(resultSet), tenantId, archiveId.toString());
        return archives.isEmpty() ? null : archives.getFirst();
    }

    public long count(String tenantId) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM access_audit_archive WHERE tenant_id = ?",
                Long.class, tenantId);
        return count == null ? 0 : count;
    }

    public List<AccessAuditArchive> findPage(String tenantId, int limit, int offset) {
        return jdbc.query("SELECT " + ARCHIVE_COLUMNS + " FROM access_audit_archive WHERE tenant_id = ? "
                        + "ORDER BY range_start, archive_id LIMIT ? OFFSET ?",
                (resultSet, rowNumber) -> mapArchive(resultSet), tenantId, limit, offset);
    }

    public AccessAuditArchive insert(AccessAuditArchive archive) {
        try {
            jdbc.update("INSERT INTO access_audit_archive (archive_id, tenant_id, requested_by, range_start, range_end, "
                            + "record_count, content_digest, object_key, object_version_id, retain_until, create_time, "
                            + "update_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    archive.archiveId().toString(), archive.tenantId(), archive.requestedBy(),
                    Timestamp.from(archive.rangeStart()),
                    Timestamp.from(archive.rangeEnd()), archive.recordCount(), archive.contentDigest(),
                    archive.objectKey(), archive.objectVersionId(), Timestamp.from(archive.retainUntil()),
                    Timestamp.from(archive.createdAt()), Timestamp.from(archive.createdAt()));
            return archive;
        } catch (DuplicateKeyException duplicate) {
            AccessAuditArchive existing = findByRange(archive.tenantId(), archive.rangeStart(), archive.rangeEnd());
            if (existing == null) throw duplicate;
            if (!existing.contentDigest().equals(archive.contentDigest())) {
                throw new IllegalStateException("An audit archive range already exists with different content", duplicate);
            }
            return existing;
        }
    }

    private List<Map<String, Object>> findRows(String sql, String tenantId, Instant from, Instant to, int limit) {
        return jdbc.query(sql, resultSet -> {
            List<Map<String, Object>> rows = new ArrayList<>();
            while (resultSet.next()) {
                Map<String, Object> values = new LinkedHashMap<>();
                var metadata = resultSet.getMetaData();
                for (int column = 1; column <= metadata.getColumnCount(); column++) {
                    Object value = resultSet.getObject(column);
                    if (value instanceof Timestamp timestamp) value = timestamp.toInstant();
                    values.put(metadata.getColumnLabel(column), value);
                }
                rows.add(values);
            }
            return rows;
        }, tenantId, Timestamp.from(from), Timestamp.from(to), limit);
    }

    private static AccessAuditArchive mapArchive(ResultSet resultSet) throws java.sql.SQLException {
        return new AccessAuditArchive(UUID.fromString(resultSet.getString("archive_id")),
                resultSet.getString("tenant_id"), resultSet.getString("requested_by"),
                resultSet.getTimestamp("range_start").toInstant(),
                resultSet.getTimestamp("range_end").toInstant(), resultSet.getInt("record_count"),
                resultSet.getString("content_digest"), resultSet.getString("object_key"),
                resultSet.getString("object_version_id"), resultSet.getTimestamp("retain_until").toInstant(),
                resultSet.getTimestamp("create_time").toInstant());
    }

    public record RetentionPolicy(int onlineRetentionDays, int archiveRetentionDays, String archiveMode) {
    }
}
