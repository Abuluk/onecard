package com.onecard.clearing.mapper;

import com.onecard.clearing.dto.ReconciliationReportQuery;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ReconciliationReportMapper {
    private final JdbcTemplate jdbc;

    public ReconciliationReportMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public ReportPage findPage(ReconciliationReportQuery query) {
        StringBuilder sql = new StringBuilder("SELECT i.import_id, i.channel_id, i.batch_id, i.status, "
                + "i.create_time, i.business_day, i.range_from, i.range_to, i.row_count, i.matched_count, i.difference_count "
                + "FROM reconciliation_import i WHERE 1 = 1");
        List<Object> parameters = new ArrayList<>();
        if (query.registeredFrom() != null) {
            sql.append(" AND i.create_time >= ?");
            parameters.add(timestamp(query.registeredFrom()));
        }
        if (query.registeredTo() != null) {
            sql.append(" AND i.create_time < ?");
            parameters.add(timestamp(query.registeredTo()));
        }
        sql.append(" AND i.create_time < ?");
        parameters.add(timestamp(query.registeredAtCutoff()));
        if (query.channelId() != null) {
            sql.append(" AND i.channel_id = ?");
            parameters.add(query.channelId());
        }
        if (query.businessDay() != null) {
            sql.append(" AND i.business_day = ?");
            parameters.add(java.sql.Date.valueOf(query.businessDay()));
        }
        if (query.status() != null) {
            sql.append(" AND i.status = ?");
            parameters.add(query.status());
        }
        if (query.differenceCode() != null) {
            sql.append(" AND (EXISTS (SELECT 1 FROM reconciliation_match m WHERE m.import_id = i.import_id "
                    + "AND m.match_status <> 'MATCHED' AND m.difference_code = ?) "
                    + "OR EXISTS (SELECT 1 FROM reconciliation_source_difference d "
                    + "WHERE d.import_id = i.import_id AND d.difference_code = ?))");
            parameters.add(query.differenceCode());
            parameters.add(query.differenceCode());
        }
        if (query.afterCreatedAt() != null) {
            sql.append(" AND (i.create_time > ? OR (i.create_time = ? AND i.import_id > ?))");
            parameters.add(timestamp(query.afterCreatedAt()));
            parameters.add(timestamp(query.afterCreatedAt()));
            parameters.add(query.afterImportId().toString());
        }
        sql.append(" ORDER BY i.create_time, i.import_id LIMIT ?");
        parameters.add(query.limit() + 1);

        List<ReportBatch> batches = jdbc.query(sql.toString(), (rs, row) -> new ReportBatch(
                UUID.fromString(rs.getString("import_id")), rs.getString("channel_id"), rs.getString("batch_id"),
                rs.getString("status"), rs.getTimestamp("create_time").toInstant(),
                localDate(rs.getDate("business_day")),
                instant(rs.getTimestamp("range_from")), instant(rs.getTimestamp("range_to")),
                rs.getInt("row_count"), rs.getInt("matched_count"), rs.getInt("difference_count")),
                parameters.toArray());
        boolean hasMore = batches.size() > query.limit();
        List<ReportBatch> items = hasMore ? List.copyOf(batches.subList(0, query.limit())) : batches;
        ReportBatch last = hasMore ? items.getLast() : null;
        return new ReportPage(items, last == null ? null : last.createdAt(),
                last == null ? null : last.importId(), hasMore);
    }

    public List<DifferenceCategory> findDifferenceCategories(List<UUID> importIds) {
        if (importIds.isEmpty()) return List.of();
        String placeholders = String.join(", ", java.util.Collections.nCopies(importIds.size(), "?"));
        String sql = "SELECT import_id, record_type, difference_code, COUNT(*) AS difference_count FROM ("
                + "SELECT import_id, 'PROVIDER_BILL' AS record_type, difference_code FROM reconciliation_match "
                + "WHERE import_id IN (" + placeholders + ") AND match_status <> 'MATCHED' "
                + "AND difference_code IS NOT NULL UNION ALL "
                + "SELECT import_id, record_type, difference_code FROM reconciliation_source_difference "
                + "WHERE import_id IN (" + placeholders + ")) differences "
                + "GROUP BY import_id, record_type, difference_code ORDER BY import_id, record_type, difference_code";
        List<Object> parameters = new ArrayList<>(importIds.size() * 2);
        importIds.forEach(id -> parameters.add(id.toString()));
        importIds.forEach(id -> parameters.add(id.toString()));
        return jdbc.query(sql, (rs, row) -> new DifferenceCategory(UUID.fromString(rs.getString("import_id")),
                rs.getString("record_type"), rs.getString("difference_code"), rs.getLong("difference_count")),
                parameters.toArray());
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static LocalDate localDate(java.sql.Date date) {
        return date == null ? null : date.toLocalDate();
    }

    private static Timestamp timestamp(Instant instant) {
        return Timestamp.from(instant.truncatedTo(ChronoUnit.MICROS));
    }

    public record ReportPage(List<ReportBatch> items, Instant nextCreatedAt, UUID nextImportId, boolean hasMore) {
        public ReportPage {
            items = List.copyOf(items);
        }
    }

    public record ReportBatch(UUID importId, String channelId, String batchId, String status, Instant createdAt,
            LocalDate businessDay, Instant rangeFrom, Instant rangeTo, int rowCount, int matchedCount,
            int billDifferenceCount) {
    }

    public record DifferenceCategory(UUID importId, String recordType, String differenceCode, long count) {
    }
}
