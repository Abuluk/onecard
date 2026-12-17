package com.onecard.clearing.mapper;

import com.onecard.clearing.dto.ReconciliationDifferenceApprovalDTO;
import com.onecard.clearing.dto.ReconciliationDifferenceReviewDTO;
import com.onecard.clearing.entity.ReconciliationDifferenceReview;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ReconciliationDifferenceReviewMapper {
    private static final String COLUMNS = "review_id, import_id, difference_id, record_type, review_round, "
            + "disposition, review_status, reviewer_subject, reviewer_comment, approver_subject, approver_comment, "
            + "create_time, update_time";
    private final JdbcTemplate jdbc;

    public ReconciliationDifferenceReviewMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean differenceExists(UUID importId, UUID differenceId, String recordType) {
        String table;
        if ("PROVIDER_BILL".equals(recordType)) table = "reconciliation_match";
        else if (java.util.Set.of("ACCOUNT_JOURNAL", "TRANSACTION", "OFFLINE_CONSUMPTION").contains(recordType)) {
            table = "reconciliation_source_difference";
        } else {
            return false;
        }
        String column = "reconciliation_match".equals(table) ? "match_id" : "difference_id";
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE import_id = ? AND " + column + " = ?"
                + ("reconciliation_match".equals(table) ? " AND match_status <> 'MATCHED' AND difference_code IS NOT NULL" : ""),
                Integer.class, importId.toString(), differenceId.toString()) > 0;
    }

    public ReconciliationDifferenceReview findLatest(UUID importId, UUID differenceId, String recordType,
            boolean lock) {
        List<ReconciliationDifferenceReview> rows = jdbc.query("SELECT " + COLUMNS
                        + " FROM reconciliation_difference_review WHERE import_id = ? AND difference_id = ? "
                        + "AND record_type = ? ORDER BY review_round DESC" + (lock ? " FOR UPDATE" : ""),
                ReconciliationDifferenceReviewMapper::map,
                importId.toString(), differenceId.toString(), recordType);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public ReconciliationDifferenceReview insert(UUID reviewId, UUID importId, UUID differenceId, String recordType,
            int round, ReconciliationDifferenceReviewDTO.Disposition disposition, String reviewer, String comment,
            Instant now) {
        jdbc.update("INSERT INTO reconciliation_difference_review (review_id, import_id, difference_id, record_type, "
                        + "review_round, disposition, review_status, reviewer_subject, reviewer_comment, create_time, "
                        + "update_time) VALUES (?, ?, ?, ?, ?, ?, 'PENDING_APPROVAL', ?, ?, ?, ?)",
                reviewId.toString(), importId.toString(), differenceId.toString(), recordType, round,
                disposition.name(), reviewer, comment, Timestamp.from(now), Timestamp.from(now));
        return findLatest(importId, differenceId, recordType, false);
    }

    public boolean decide(UUID reviewId, ReconciliationDifferenceReview.Status status, String approver,
            String comment, Instant now) {
        return jdbc.update("UPDATE reconciliation_difference_review SET review_status = ?, approver_subject = ?, "
                        + "approver_comment = ?, update_time = ? WHERE review_id = ? AND review_status = 'PENDING_APPROVAL'",
                status.name(), approver, comment, Timestamp.from(now), reviewId.toString()) == 1;
    }

    private static ReconciliationDifferenceReview map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new ReconciliationDifferenceReview(UUID.fromString(rs.getString("review_id")),
                UUID.fromString(rs.getString("import_id")), UUID.fromString(rs.getString("difference_id")),
                rs.getString("record_type"), rs.getInt("review_round"),
                ReconciliationDifferenceReviewDTO.Disposition.valueOf(rs.getString("disposition")),
                ReconciliationDifferenceReview.Status.valueOf(rs.getString("review_status")),
                rs.getString("reviewer_subject"), rs.getString("reviewer_comment"),
                rs.getString("approver_subject"), rs.getString("approver_comment"),
                rs.getTimestamp("create_time").toInstant(), rs.getTimestamp("update_time").toInstant());
    }
}
