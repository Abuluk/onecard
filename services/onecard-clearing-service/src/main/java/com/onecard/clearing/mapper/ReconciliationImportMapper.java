package com.onecard.clearing.mapper;

import com.onecard.clearing.api.dto.ReconciliationImportDTO;
import com.onecard.clearing.entity.ReconciliationImport;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ReconciliationImportMapper {
    private static final String COLUMNS = "import_id, channel_id, batch_id, object_ref, object_sha256, row_count, "
            + "rule_version, status, matched_count, difference_count, business_day, range_from, range_to, "
            + "supersedes_import_id, recheck_reason, import_revision, create_time";
    private final JdbcTemplate jdbc;

    public ReconciliationImportMapper(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public void insert(UUID id, ReconciliationImportDTO request, String ruleVersion, int importRevision, Instant now) {
        jdbc.update("INSERT INTO reconciliation_import (import_id, channel_id, batch_id, object_ref, object_sha256, "
                        + "row_count, rule_version, status, business_day, range_from, range_to, supersedes_import_id, "
                        + "recheck_reason, import_revision, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, 'REGISTERED', ?, ?, ?, ?, ?, ?, ?, ?)",
                id.toString(), request.channelId(), request.batchId(), request.objectRef(),
                request.objectSha256().toLowerCase(), request.rowCount(), ruleVersion,
                java.sql.Date.valueOf(request.businessDay()),
                Timestamp.from(com.onecard.clearing.service.ClearingBusinessDay.from(request.businessDay())),
                Timestamp.from(com.onecard.clearing.service.ClearingBusinessDay.to(request.businessDay())),
                request.recheckOfImportId() == null ? null : request.recheckOfImportId().toString(),
                request.recheckReason(), importRevision,
                Timestamp.from(now), Timestamp.from(now));
    }

    public ReconciliationImport findByBatch(String channelId, String batchId) {
        return find("channel_id = ? AND batch_id = ?", channelId, batchId);
    }

    public int countByDigestAndBusinessDay(String channelId, String digest, LocalDate businessDay) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_import "
                        + "WHERE channel_id = ? AND object_sha256 = ? AND business_day = ?",
                Integer.class, channelId, digest.toLowerCase(), java.sql.Date.valueOf(businessDay));
    }

    public int countRechecks(UUID importId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_import WHERE supersedes_import_id = ?",
                Integer.class, importId.toString());
    }

    public int countByBatch(String channelId, String batchId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_import WHERE channel_id = ? AND batch_id = ?",
                Integer.class, channelId, batchId);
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
                        localDate(rs.getDate("business_day")),
                        instant(rs.getTimestamp("range_from")), instant(rs.getTimestamp("range_to")),
                        uuid(rs.getString("supersedes_import_id")), rs.getString("recheck_reason"),
                        rs.getInt("import_revision"), rs.getTimestamp("create_time").toInstant()), parameters);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static LocalDate localDate(java.sql.Date date) {
        return date == null ? null : date.toLocalDate();
    }

    private static UUID uuid(String value) {
        return value == null ? null : UUID.fromString(value);
    }
}
