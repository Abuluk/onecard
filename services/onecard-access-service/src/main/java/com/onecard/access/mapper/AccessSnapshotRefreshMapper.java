package com.onecard.access.mapper;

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
        Timestamp timestamp = Timestamp.from(changedAt);
        jdbc.update("MERGE INTO access_snapshot_refresh_scope target "
                        + "USING (VALUES (?, ?, ?)) source(tenant_id, scope_ref, changed_at) "
                        + "ON target.tenant_id = source.tenant_id AND target.scope_ref = source.scope_ref "
                        + "WHEN MATCHED THEN UPDATE SET requested_revision = target.requested_revision + 1, "
                        + "update_time = source.changed_at "
                        + "WHEN NOT MATCHED THEN INSERT (tenant_id, scope_ref, requested_revision, processed_revision, "
                        + "create_time, update_time) VALUES (source.tenant_id, source.scope_ref, 1, 0, "
                        + "source.changed_at, source.changed_at)", tenantId, scopeRef, timestamp);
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
