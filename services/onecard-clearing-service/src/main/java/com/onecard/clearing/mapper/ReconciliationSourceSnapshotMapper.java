package com.onecard.clearing.mapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ReconciliationSourceSnapshotMapper {
    private final JdbcTemplate jdbc;

    public ReconciliationSourceSnapshotMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID importId, String sourceName, Instant snapshotAt, Instant completeThrough,
            boolean complete, int recordCount, String contentSha256, Instant createdAt) {
        jdbc.update("INSERT INTO reconciliation_source_snapshot (snapshot_id, import_id, source_name, snapshot_at, "
                        + "complete_through, is_complete, record_count, content_sha256, create_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID().toString(), importId.toString(), sourceName, Timestamp.from(snapshotAt),
                Timestamp.from(completeThrough), complete, recordCount, contentSha256, Timestamp.from(createdAt));
    }

    public int countByImportAndSource(UUID importId, String sourceName) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_source_snapshot "
                + "WHERE import_id = ? AND source_name = ?", Integer.class, importId.toString(), sourceName);
    }

}
