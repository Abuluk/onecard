package com.onecard.access.mapper;

import com.onecard.access.api.dto.SignedAccessConsumptionSnapshotVO;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

@Repository
public class AccessConsumptionSnapshotMapper {

    private final JdbcTemplate jdbc;

    public AccessConsumptionSnapshotMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long allocateNextVersion(String tenantId, String scopeRef, Instant allocatedAt) {
        try {
            jdbc.update("INSERT INTO access_consumption_snapshot_scope (tenant_id, scope_ref, current_version, "
                            + "create_time, update_time) VALUES (?, ?, 0, ?, ?)",
                    tenantId, scopeRef, Timestamp.from(allocatedAt), Timestamp.from(allocatedAt));
        } catch (DuplicateKeyException duplicate) {
            // The existing scope row serializes version allocation below.
        }
        long currentVersion = jdbc.queryForObject("SELECT current_version FROM access_consumption_snapshot_scope "
                        + "WHERE tenant_id = ? AND scope_ref = ? FOR UPDATE", Long.class, tenantId, scopeRef);
        long nextVersion = Math.addExact(currentVersion, 1);
        jdbc.update("UPDATE access_consumption_snapshot_scope SET current_version = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND scope_ref = ?",
                nextVersion, Timestamp.from(allocatedAt), tenantId, scopeRef);
        return nextVersion;
    }

    public void insert(SignedAccessConsumptionSnapshotVO signedSnapshot, String payloadJson, Instant storedAt) {
        var payload = signedSnapshot.payload();
        jdbc.update("INSERT INTO access_consumption_snapshot (snapshot_id, tenant_id, scope_ref, version, issued_at, "
                        + "expires_at, content_digest, key_id, signature_algorithm, payload_json, create_time, "
                        + "update_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                payload.snapshotId().toString(), payload.tenantId(), payload.scopeRef(), payload.version(),
                Timestamp.from(payload.issuedAt()), Timestamp.from(payload.expiresAt()), signedSnapshot.contentDigest(),
                signedSnapshot.keyId(), signedSnapshot.signatureAlgorithm(), payloadJson, Timestamp.from(storedAt),
                Timestamp.from(storedAt));
    }

    public String findLatestPayloadJson(String tenantId, String scopeRef) {
        List<String> payloads = jdbc.query("SELECT payload_json FROM access_consumption_snapshot "
                        + "WHERE tenant_id = ? AND scope_ref = ? ORDER BY version DESC LIMIT 1",
                (resultSet, rowNumber) -> resultSet.getString("payload_json"), tenantId, scopeRef);
        return payloads.isEmpty() ? null : payloads.getFirst();
    }
}
