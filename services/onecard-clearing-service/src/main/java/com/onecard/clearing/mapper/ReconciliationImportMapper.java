package com.onecard.clearing.mapper;

import com.onecard.clearing.api.dto.ReconciliationImportDTO;
import com.onecard.clearing.entity.ReconciliationImport;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ReconciliationImportMapper {
    private static final String COLUMNS = "import_id, channel_id, batch_id, object_ref, object_sha256, row_count, status, create_time";
    private final JdbcTemplate jdbc;

    public ReconciliationImportMapper(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public void insert(UUID id, ReconciliationImportDTO request, Instant now) {
        jdbc.update("INSERT INTO reconciliation_import (import_id, channel_id, batch_id, object_ref, object_sha256, "
                        + "row_count, status, create_time, update_time) VALUES (?, ?, ?, ?, ?, ?, 'REGISTERED', ?, ?)",
                id.toString(), request.channelId(), request.batchId(), request.objectRef(),
                request.objectSha256().toLowerCase(), request.rowCount(), Timestamp.from(now), Timestamp.from(now));
    }

    public ReconciliationImport findByBatch(String channelId, String batchId) {
        return find("channel_id = ? AND batch_id = ?", channelId, batchId);
    }

    public ReconciliationImport findByDigest(String channelId, String digest) {
        return find("channel_id = ? AND object_sha256 = ?", channelId, digest.toLowerCase());
    }

    private ReconciliationImport find(String where, Object... parameters) {
        List<ReconciliationImport> rows = jdbc.query("SELECT " + COLUMNS + " FROM reconciliation_import WHERE " + where,
                (rs, row) -> new ReconciliationImport(UUID.fromString(rs.getString("import_id")),
                        rs.getString("channel_id"), rs.getString("batch_id"), rs.getString("object_ref"),
                        rs.getString("object_sha256"), rs.getInt("row_count"), rs.getString("status"),
                        rs.getTimestamp("create_time").toInstant()), parameters);
        return rows.isEmpty() ? null : rows.getFirst();
    }
}
