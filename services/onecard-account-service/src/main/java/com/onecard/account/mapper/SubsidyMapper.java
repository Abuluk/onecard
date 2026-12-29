package com.onecard.account.mapper;

import com.onecard.account.dto.CreateSubsidyBatchDTO;
import com.onecard.account.dto.SubsidyScopeType;
import com.onecard.account.vo.SubsidyBatchPageVO;
import com.onecard.account.vo.SubsidyBatchVO;
import com.onecard.account.vo.SubsidyRecipientPageVO;
import com.onecard.account.vo.SubsidyRecipientVO;
import com.onecard.account.vo.SubsidyScopeVO;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class SubsidyMapper {
    private static final RowMapper<SubsidyBatchVO> BATCH_ROW = (rs, row) -> new SubsidyBatchVO(
            UUID.fromString(rs.getString("batch_id")), rs.getString("name"), rs.getString("department"),
            SubsidyScopeType.valueOf(rs.getString("scope_type")), rs.getString("scope_value"),
            amount(rs.getBigDecimal("amount_per_recipient")), rs.getInt("recipient_count"),
            amount(rs.getBigDecimal("total_amount")), rs.getInt("approved_count"), rs.getInt("issued_count"),
            rs.getString("status"), rs.getString("created_by"), rs.getTimestamp("create_time").toInstant(),
            rs.getTimestamp("update_time").toInstant());
    private final JdbcTemplate jdbc;

    public SubsidyMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<SubsidyScopeVO> scopes() {
        return jdbc.query("SELECT subject_source, COUNT(*) AS active_accounts FROM account_record "
                        + "WHERE status = 'ACTIVE' GROUP BY subject_source ORDER BY subject_source",
                (rs, row) -> new SubsidyScopeVO(rs.getString("subject_source"), rs.getLong("active_accounts")));
    }

    public List<UUID> activeAccountsBySource(String subjectSource, int limit) {
        return jdbc.query("SELECT account_id FROM account_record WHERE status = 'ACTIVE' AND subject_source = ? "
                        + "ORDER BY account_id LIMIT ?",
                (rs, row) -> UUID.fromString(rs.getString("account_id")), subjectSource, limit);
    }

    public List<UUID> activeAccounts(List<UUID> accountIds) {
        if (accountIds.isEmpty()) return List.of();
        String placeholders = String.join(",", java.util.Collections.nCopies(accountIds.size(), "?"));
        List<Object> parameters = accountIds.stream().map(UUID::toString).map(value -> (Object) value).toList();
        return jdbc.query("SELECT account_id FROM account_record WHERE status = 'ACTIVE' AND account_id IN ("
                        + placeholders + ") ORDER BY account_id",
                (rs, row) -> UUID.fromString(rs.getString("account_id")), parameters.toArray());
    }

    public SubsidyBatchVO findByOperationId(UUID operationId) {
        List<SubsidyBatchVO> rows = jdbc.query(batchSelect("WHERE b.operation_id = ?"), BATCH_ROW,
                operationId.toString());
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public SubsidyBatchVO findById(UUID batchId) {
        List<SubsidyBatchVO> rows = jdbc.query(batchSelect("WHERE b.batch_id = ?"), BATCH_ROW, batchId.toString());
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public SubsidyBatchVO findByIdForUpdate(UUID batchId) {
        jdbc.query("SELECT batch_id FROM subsidy_batch WHERE batch_id = ? FOR UPDATE", rs -> null, batchId.toString());
        return findById(batchId);
    }

    public List<UUID> recipientAccountIds(UUID batchId) {
        return jdbc.query("SELECT account_id FROM subsidy_recipient WHERE batch_id = ? ORDER BY account_id",
                (rs, row) -> UUID.fromString(rs.getString("account_id")), batchId.toString());
    }

    public String batchReason(UUID batchId) {
        List<String> rows = jdbc.query("SELECT reason FROM subsidy_batch WHERE batch_id = ?",
                (rs, row) -> rs.getString("reason"), batchId.toString());
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public void create(UUID batchId, CreateSubsidyBatchDTO request, String scopeValue, String actor,
            List<UUID> accountIds, BigDecimal totalAmount) {
        jdbc.update("INSERT INTO subsidy_batch (batch_id, operation_id, name, department, scope_type, scope_value, "
                        + "amount_per_recipient, recipient_count, total_amount, status, created_by, reason) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING_APPROVAL', ?, ?)",
                batchId.toString(), request.operationId().toString(), request.name().trim(), request.department().trim(),
                request.scopeType().name(), scopeValue, request.amountPerRecipient(), accountIds.size(), totalAmount,
                actor, request.reason().trim());

        jdbc.batchUpdate("INSERT INTO subsidy_recipient (batch_id, account_id, amount, status, operation_id) "
                        + "VALUES (?, ?, ?, 'PENDING', ?)", accountIds, 250,
                (statement, accountId) -> {
                    statement.setString(1, batchId.toString());
                    statement.setString(2, accountId.toString());
                    statement.setBigDecimal(3, request.amountPerRecipient());
                    statement.setString(4, recipientOperationId(batchId, accountId));
                });
    }

    public SubsidyBatchPageVO page(String search, int page, int size) {
        String term = search == null ? "" : search.trim();
        String pattern = "%" + term + "%";
        List<SubsidyBatchVO> items = jdbc.query(batchSelect("WHERE (? = '' OR b.name LIKE ? OR b.department LIKE ? "
                        + "OR b.scope_value LIKE ? OR b.batch_id LIKE ?) ORDER BY b.create_time DESC, b.batch_id DESC "
                        + "LIMIT ? OFFSET ?"), BATCH_ROW, term, pattern, pattern, pattern, pattern, size,
                (long) page * size);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM subsidy_batch "
                        + "WHERE (? = '' OR name LIKE ? OR department LIKE ? OR scope_value LIKE ? OR batch_id LIKE ?)",
                Long.class, term, pattern, pattern, pattern, pattern);
        return new SubsidyBatchPageVO(items, page, size, total == null ? 0 : total);
    }

    public Approval findApprovalByOperation(UUID operationId) {
        List<Approval> rows = jdbc.query("SELECT batch_id, operation_id, approver_subject, decision, comment "
                        + "FROM subsidy_approval WHERE operation_id = ?",
                (rs, row) -> new Approval(UUID.fromString(rs.getString("batch_id")),
                        UUID.fromString(rs.getString("operation_id")), rs.getString("approver_subject"),
                        rs.getString("decision"), rs.getString("comment")), operationId.toString());
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public Approval findApprovalBySubject(UUID batchId, String subject) {
        List<Approval> rows = jdbc.query("SELECT batch_id, operation_id, approver_subject, decision, comment "
                        + "FROM subsidy_approval WHERE batch_id = ? AND approver_subject = ?",
                (rs, row) -> new Approval(UUID.fromString(rs.getString("batch_id")),
                        UUID.fromString(rs.getString("operation_id")), rs.getString("approver_subject"),
                        rs.getString("decision"), rs.getString("comment")), batchId.toString(), subject);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public void addApproval(UUID batchId, UUID operationId, String subject, String decision, String comment) {
        jdbc.update("INSERT INTO subsidy_approval (approval_id, batch_id, operation_id, approver_subject, decision, comment) "
                        + "VALUES (?, ?, ?, ?, ?, ?)", UUID.randomUUID().toString(), batchId.toString(),
                operationId.toString(), subject, decision, comment);
    }

    public int approvedCount(UUID batchId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM subsidy_approval "
                + "WHERE batch_id = ? AND decision = 'APPROVE'", Integer.class, batchId.toString());
        return count == null ? 0 : count;
    }

    public void updateStatus(UUID batchId, String status) {
        jdbc.update("UPDATE subsidy_batch SET status = ?, update_time = CURRENT_TIMESTAMP(6) WHERE batch_id = ?",
                status, batchId.toString());
    }

    public SubsidyRecipientVO recipientForUpdate(UUID batchId, UUID accountId) {
        jdbc.query("SELECT account_id FROM subsidy_recipient WHERE batch_id = ? AND account_id = ? FOR UPDATE",
                rs -> null, batchId.toString(), accountId.toString());
        return recipient(batchId, accountId);
    }

    public SubsidyRecipientVO recipient(UUID batchId, UUID accountId) {
        List<SubsidyRecipientVO> rows = jdbc.query("SELECT account_id, amount, status, operation_id, journal_id, update_time "
                        + "FROM subsidy_recipient WHERE batch_id = ? AND account_id = ?",
                SubsidyMapper::mapRecipient, batchId.toString(), accountId.toString());
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public SubsidyRecipientPageVO recipients(UUID batchId, int page, int size) {
        List<SubsidyRecipientVO> items = jdbc.query("SELECT account_id, amount, status, operation_id, journal_id, update_time "
                        + "FROM subsidy_recipient WHERE batch_id = ? ORDER BY account_id LIMIT ? OFFSET ?",
                SubsidyMapper::mapRecipient, batchId.toString(), size, (long) page * size);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM subsidy_recipient WHERE batch_id = ?", Long.class,
                batchId.toString());
        return new SubsidyRecipientPageVO(items, page, size, total == null ? 0 : total);
    }

    public int issuedCount(UUID batchId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM subsidy_recipient "
                + "WHERE batch_id = ? AND status = 'ISSUED'", Integer.class, batchId.toString());
        return count == null ? 0 : count;
    }

    public void markIssued(UUID batchId, UUID accountId, UUID journalId) {
        jdbc.update("UPDATE subsidy_recipient SET status = 'ISSUED', journal_id = ?, "
                        + "update_time = CURRENT_TIMESTAMP(6) WHERE batch_id = ? AND account_id = ? AND status = 'PENDING'",
                journalId.toString(), batchId.toString(), accountId.toString());
    }

    public void audit(String operationId, String actor, String action, UUID batchId, String reason) {
        jdbc.update("INSERT INTO account_audit (audit_id, operation_id, actor_service, action, entity_type, "
                        + "entity_id, reason, outcome, trace_id) VALUES (?, ?, ?, ?, 'SUBSIDY_BATCH', ?, ?, 'SUCCESS', ?)",
                UUID.randomUUID().toString(), operationId, actor, action, batchId.toString(), reason,
                org.slf4j.MDC.get("traceId"));
    }

    public static String recipientOperationId(UUID batchId, UUID accountId) {
        return "subsidy:" + batchId + ":" + accountId;
    }

    private static String batchSelect(String suffix) {
        return "SELECT b.batch_id, b.name, b.department, b.scope_type, b.scope_value, b.amount_per_recipient, "
                + "b.recipient_count, b.total_amount, b.status, b.created_by, b.create_time, b.update_time, "
                + "COALESCE(a.approved_count, 0) AS approved_count, COALESCE(r.issued_count, 0) AS issued_count "
                + "FROM subsidy_batch b LEFT JOIN (SELECT batch_id, COUNT(*) AS approved_count FROM subsidy_approval "
                + "WHERE decision = 'APPROVE' GROUP BY batch_id) a ON a.batch_id = b.batch_id "
                + "LEFT JOIN (SELECT batch_id, COUNT(*) AS issued_count FROM subsidy_recipient "
                + "WHERE status = 'ISSUED' GROUP BY batch_id) r ON r.batch_id = b.batch_id " + suffix;
    }

    private static SubsidyRecipientVO mapRecipient(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        String journalId = rs.getString("journal_id");
        return new SubsidyRecipientVO(UUID.fromString(rs.getString("account_id")), amount(rs.getBigDecimal("amount")),
                rs.getString("status"), rs.getString("operation_id"),
                journalId == null ? null : UUID.fromString(journalId), rs.getTimestamp("update_time").toInstant());
    }

    private static String amount(BigDecimal value) {
        return value.setScale(2).toPlainString();
    }

    public record Approval(UUID batchId, UUID operationId, String subject, String decision, String comment) {
    }
}
