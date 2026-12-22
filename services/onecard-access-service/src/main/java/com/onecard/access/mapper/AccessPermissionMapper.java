package com.onecard.access.mapper;

import com.onecard.access.api.dto.AccessPermissionDTO;
import com.onecard.access.api.dto.AccessPermissionStatus;
import com.onecard.access.api.dto.AccessSnapshotGrantDTO;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class AccessPermissionMapper {

    private final JdbcTemplate jdbc;

    public AccessPermissionMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Decision synchronize(AccessPermissionDTO permission, String contentDigest, Instant changedAt) {
        try {
            jdbc.update("INSERT INTO access_permission (permission_id, tenant_id, source_system, source_subject_ref, "
                            + "permission_ref, scope_ref, source_revision, valid_from, valid_until, status, "
                            + "content_digest, create_time, update_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    UUID.randomUUID().toString(), permission.tenantId(), permission.sourceSystem(),
                    permission.sourceSubjectRef(), permission.permissionRef(), permission.scopeRef(),
                    permission.sourceRevision(), Timestamp.from(permission.validFrom()),
                    Timestamp.from(permission.validUntil()), permission.status().name(), contentDigest,
                    Timestamp.from(changedAt), Timestamp.from(changedAt));
            return Decision.APPLIED;
        } catch (DuplicateKeyException duplicateKeyException) {
            int updated = jdbc.update("UPDATE access_permission SET scope_ref = ?, source_revision = ?, valid_from = ?, "
                            + "valid_until = ?, status = ?, content_digest = ?, update_time = ? "
                            + "WHERE tenant_id = ? AND source_system = ? AND source_subject_ref = ? "
                            + "AND permission_ref = ? AND source_revision < ?",
                    permission.scopeRef(), permission.sourceRevision(), Timestamp.from(permission.validFrom()),
                    Timestamp.from(permission.validUntil()), permission.status().name(), contentDigest,
                    Timestamp.from(changedAt), permission.tenantId(), permission.sourceSystem(),
                    permission.sourceSubjectRef(), permission.permissionRef(), permission.sourceRevision());
            if (updated == 1) {
                return Decision.APPLIED;
            }

            StoredPermission current = find(permission);
            if (current == null) {
                throw duplicateKeyException;
            }
            if (permission.sourceRevision() < current.sourceRevision()) {
                return Decision.STALE;
            }
            if (permission.sourceRevision() > current.sourceRevision()) {
                throw new IllegalStateException("Permission revision changed while applying a newer source update");
            }
            return current.contentDigest().equals(contentDigest) ? Decision.DUPLICATE : Decision.CONFLICT;
        }
    }

    public List<AccessSnapshotGrantDTO> findSnapshotGrants(String tenantId, String scopeRef, Instant issuedAt,
            Instant expiresAt) {
        return jdbc.query("SELECT source_system, source_revision, source_subject_ref, permission_ref, valid_from, "
                        + "valid_until FROM access_permission WHERE tenant_id = ? AND scope_ref = ? "
                        + "AND status = 'ACTIVE' AND valid_until > ? AND valid_from < ? "
                        + "ORDER BY source_system, source_subject_ref, permission_ref, valid_from, valid_until",
                (resultSet, rowNumber) -> new AccessSnapshotGrantDTO(resultSet.getString("source_system"),
                        resultSet.getLong("source_revision"), resultSet.getString("source_subject_ref"),
                        resultSet.getString("permission_ref"), resultSet.getTimestamp("valid_from").toInstant(),
                        resultSet.getTimestamp("valid_until").toInstant()),
                tenantId, scopeRef, Timestamp.from(issuedAt), Timestamp.from(expiresAt));
    }

    public List<AccessPermissionDTO> findActiveForSubject(String tenantId, String sourceSystem,
            String sourceSubjectRef) {
        return jdbc.query("SELECT tenant_id, source_system, source_subject_ref, permission_ref, scope_ref, "
                        + "source_revision, valid_from, valid_until FROM access_permission WHERE tenant_id = ? "
                        + "AND source_system = ? AND source_subject_ref = ? AND status = 'ACTIVE' "
                        + "ORDER BY scope_ref, permission_ref",
                (resultSet, rowNumber) -> new AccessPermissionDTO(resultSet.getString("tenant_id"),
                        resultSet.getString("source_system"), resultSet.getString("source_subject_ref"),
                        resultSet.getString("permission_ref"), resultSet.getString("scope_ref"),
                        resultSet.getLong("source_revision"), resultSet.getTimestamp("valid_from").toInstant(),
                        resultSet.getTimestamp("valid_until").toInstant(), AccessPermissionStatus.ACTIVE),
                tenantId, sourceSystem, sourceSubjectRef);
    }

    public List<AccessPermissionDTO> findForSubject(String tenantId, String sourceSystem, String sourceSubjectRef) {
        return jdbc.query("SELECT tenant_id, source_system, source_subject_ref, permission_ref, scope_ref, "
                        + "source_revision, valid_from, valid_until, status FROM access_permission WHERE tenant_id = ? "
                        + "AND source_system = ? AND source_subject_ref = ? ORDER BY scope_ref, permission_ref",
                (resultSet, rowNumber) -> new AccessPermissionDTO(resultSet.getString("tenant_id"),
                        resultSet.getString("source_system"), resultSet.getString("source_subject_ref"),
                        resultSet.getString("permission_ref"), resultSet.getString("scope_ref"),
                        resultSet.getLong("source_revision"), resultSet.getTimestamp("valid_from").toInstant(),
                        resultSet.getTimestamp("valid_until").toInstant(),
                        AccessPermissionStatus.valueOf(resultSet.getString("status"))), tenantId, sourceSystem,
                sourceSubjectRef);
    }

    public List<AccessPermissionDTO> findActiveForScope(String tenantId, String scopeRef) {
        return jdbc.query("SELECT tenant_id, source_system, source_subject_ref, permission_ref, scope_ref, "
                        + "source_revision, valid_from, valid_until FROM access_permission WHERE tenant_id = ? "
                        + "AND scope_ref = ? AND status = 'ACTIVE' ORDER BY source_subject_ref, permission_ref",
                (resultSet, rowNumber) -> new AccessPermissionDTO(resultSet.getString("tenant_id"),
                        resultSet.getString("source_system"), resultSet.getString("source_subject_ref"),
                        resultSet.getString("permission_ref"), resultSet.getString("scope_ref"),
                        resultSet.getLong("source_revision"), resultSet.getTimestamp("valid_from").toInstant(),
                        resultSet.getTimestamp("valid_until").toInstant(), AccessPermissionStatus.ACTIVE), tenantId,
                scopeRef);
    }

    private StoredPermission find(AccessPermissionDTO permission) {
        return jdbc.query("SELECT source_revision, content_digest FROM access_permission WHERE tenant_id = ? "
                        + "AND source_system = ? AND source_subject_ref = ? AND permission_ref = ?",
                (resultSet, rowNumber) -> new StoredPermission(resultSet.getLong("source_revision"),
                        resultSet.getString("content_digest")),
                permission.tenantId(), permission.sourceSystem(), permission.sourceSubjectRef(),
                permission.permissionRef()).stream().findFirst().orElse(null);
    }

    private record StoredPermission(long sourceRevision, String contentDigest) {
    }

    public enum Decision {
        APPLIED,
        DUPLICATE,
        STALE,
        CONFLICT
    }
}
