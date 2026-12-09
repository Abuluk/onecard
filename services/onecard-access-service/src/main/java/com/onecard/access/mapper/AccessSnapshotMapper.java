package com.onecard.access.mapper;

import com.onecard.access.api.dto.SignedAccessSnapshotVO;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;

@Repository
public class AccessSnapshotMapper {

    private final JdbcTemplate jdbc;

    public AccessSnapshotMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long allocateNextVersion(String tenantId, String scopeRef, Instant allocatedAt) {
        try {
            jdbc.update("INSERT INTO access_snapshot_scope (tenant_id, scope_ref, current_version, create_time, "
                            + "update_time) VALUES (?, ?, 0, ?, ?)",
                    tenantId, scopeRef, Timestamp.from(allocatedAt), Timestamp.from(allocatedAt));
        } catch (DuplicateKeyException duplicateKeyException) {
            // The existing scope row serializes version allocation below.
        }

        long currentVersion = jdbc.queryForObject("SELECT current_version FROM access_snapshot_scope "
                + "WHERE tenant_id = ? AND scope_ref = ? FOR UPDATE", Long.class, tenantId, scopeRef);
        long nextVersion = Math.addExact(currentVersion, 1);
        jdbc.update("UPDATE access_snapshot_scope SET current_version = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND scope_ref = ?",
                nextVersion, Timestamp.from(allocatedAt), tenantId, scopeRef);
        return nextVersion;
    }

    public void insert(SignedAccessSnapshotVO signedSnapshot, String payloadJson, Instant storedAt) {
        var payload = signedSnapshot.payload();
        jdbc.update("INSERT INTO access_policy_snapshot (snapshot_id, tenant_id, scope_ref, version, issued_at, "
                        + "expires_at, content_digest, payload_json, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                payload.snapshotId().toString(), payload.tenantId(), payload.scopeRef(), payload.version(),
                Timestamp.from(payload.issuedAt()), Timestamp.from(payload.expiresAt()),
                signedSnapshot.contentDigest(), payloadJson, Timestamp.from(storedAt), Timestamp.from(storedAt));
    }

}
