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
    private static final String COLUMNS = "import_id, channel_id, batch_id, object_ref, object_sha256, row_count, "
            + "rule_version, status, matched_count, difference_count, range_from, range_to, create_time";
    private final JdbcTemplate jdbc;

    public ReconciliationImportMapper(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public void insert(UUID id, ReconciliationImportDTO request, String ruleVersion, Instant now) {
        jdbc.update("INSERT INTO reconciliation_import (import_id, channel_id, batch_id, object_ref, object_sha256, "
                        + "row_count, rule_version, status, range_from, range_to, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, 'REGISTERED', ?, ?, ?, ?)",
                id.toString(), request.channelId(), request.batchId(), request.objectRef(),
                request.objectSha256().toLowerCase(), request.rowCount(), ruleVersion,
                Timestamp.from(request.from()), Timestamp.from(request.to()), Timestamp.from(now), Timestamp.from(now));
    }

    public ReconciliationImport findByBatch(String channelId, String batchId) {
        return find("channel_id = ? AND batch_id = ?", channelId, batchId);
    }

    public ReconciliationImport findByDigest(String channelId, String digest) {
        return find("channel_id = ? AND object_sha256 = ?", channelId, digest.toLowerCase());
    }

    public ReconciliationImport findByIdForUpdate(UUID importId) {
        return find("import_id = ? FOR UPDATE", importId.toString());
    }

    public ReconciliationImport findById(UUID importId) {
        return find("import_id = ?", importId.toString());
    }

    public boolean updateProcessingResult(UUID importId, String status, int matchedCount, int differenceCount,
            Instant now) {
        return jdbc.update("UPDATE reconciliation_import SET status = ?, matched_count = ?, difference_count = ?, "
                        + "update_time = ? WHERE import_id = ? AND status = 'REGISTERED'",
                status, matchedCount, differenceCount, Timestamp.from(now), importId.toString()) == 1;
    }

    public int countPendingReconciliation() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_import "
                + "WHERE status IN ('REGISTERED', 'MANUAL_REVIEW', 'EMPTY_TEMPLATE')", Integer.class);
    }

    private ReconciliationImport find(String where, Object... parameters) {
        List<ReconciliationImport> rows = jdbc.query("SELECT " + COLUMNS + " FROM reconciliation_import WHERE " + where,
                (rs, row) -> new ReconciliationImport(UUID.fromString(rs.getString("import_id")),
                        rs.getString("channel_id"), rs.getString("batch_id"), rs.getString("object_ref"),
                        rs.getString("object_sha256"), rs.getInt("row_count"), rs.getString("rule_version"),
                        rs.getString("status"),
                        rs.getInt("matched_count"), rs.getInt("difference_count"),
                        instant(rs.getTimestamp("range_from")), instant(rs.getTimestamp("range_to")),
                        rs.getTimestamp("create_time").toInstant()), parameters);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
