package com.onecard.access.mapper;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

@Repository
public class AccessSnapshotRefreshMapper {

    private final JdbcTemplate jdbc;

    public AccessSnapshotRefreshMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void requestRefresh(String tenantId, String scopeRef, Instant changedAt) {
        try {
            jdbc.update("INSERT INTO access_snapshot_refresh_scope (tenant_id, scope_ref, requested_revision, "
                            + "processed_revision, create_time, update_time) VALUES (?, ?, 1, 0, ?, ?)",
                    tenantId, scopeRef, Timestamp.from(changedAt), Timestamp.from(changedAt));
        } catch (DuplicateKeyException duplicate) {
            jdbc.update("UPDATE access_snapshot_refresh_scope SET requested_revision = requested_revision + 1, "
                            + "update_time = ? WHERE tenant_id = ? AND scope_ref = ?",
                    Timestamp.from(changedAt), tenantId, scopeRef);
        }
    }

    public List<RefreshRequest> findPendingForUpdate(int limit) {
        return jdbc.query("SELECT tenant_id, scope_ref, requested_revision FROM access_snapshot_refresh_scope "
                        + "WHERE processed_revision < requested_revision ORDER BY update_time, tenant_id, scope_ref "
                        + "LIMIT ? FOR UPDATE",
                (resultSet, rowNumber) -> new RefreshRequest(resultSet.getString("tenant_id"),
                        resultSet.getString("scope_ref"), resultSet.getLong("requested_revision")), limit);
    }

    public void markProcessed(RefreshRequest request, Instant processedAt) {
        int updated = jdbc.update("UPDATE access_snapshot_refresh_scope SET processed_revision = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND scope_ref = ? AND processed_revision < ? "
                        + "AND requested_revision >= ?",
                request.requestedRevision(), Timestamp.from(processedAt), request.tenantId(), request.scopeRef(),
                request.requestedRevision(), request.requestedRevision());
        if (updated != 1) throw new IllegalStateException("Snapshot refresh scope changed while being processed");
    }

    public record RefreshRequest(String tenantId, String scopeRef, long requestedRevision) {
    }
}
