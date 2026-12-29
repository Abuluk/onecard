package com.onecard.clearing.mapper;

import com.onecard.clearing.vo.ClearingAdminAuditRecordVO;
import com.onecard.clearing.vo.ClearingMerchantPageVO;
import com.onecard.clearing.vo.ClearingMerchantTerminalVO;
import com.onecard.clearing.vo.ClearingMerchantVO;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ClearingMerchantMapper {
    private final JdbcTemplate jdbc;

    public ClearingMerchantMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Operation findOperation(String operationId) {
        List<Operation> rows = jdbc.query("SELECT request_hash, action, entity_type, entity_id "
                        + "FROM clearing_admin_audit WHERE operation_id = ?",
                (rs, row) -> new Operation(rs.getString("request_hash"), rs.getString("action"),
                        rs.getString("entity_type"), rs.getString("entity_id")), operationId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public ClearingMerchantVO create(String merchantId, String name, String category, String area, String tenantId,
            String terminalId, String windowName, String operationId, String requestHash, String actor) {
        jdbc.update("INSERT INTO clearing_merchant (merchant_id, name, category, area, status, create_operation_id) "
                        + "VALUES (?, ?, ?, ?, 'ACTIVE', ?)", merchantId, name, category, area, operationId);
        jdbc.update("INSERT INTO clearing_merchant_terminal (tenant_id, terminal_id, merchant_id, window_name, "
                        + "status, update_operation_id) VALUES (?, ?, ?, ?, 'ACTIVE', ?)",
                tenantId, terminalId, merchantId, windowName, operationId);
        insertAudit(operationId, requestHash, actor, "MERCHANT_CREATED", "MERCHANT", merchantId,
                "Merchant and first terminal mapping created");
        return find(merchantId);
    }

    public ClearingMerchantPageVO page(String search, int page, int size) {
        String term = search == null ? "" : search.trim();
        String pattern = "%" + term + "%";
        List<ClearingMerchantVO> items = jdbc.query("SELECT m.merchant_id, m.name, m.category, m.area, m.status, "
                        + "COUNT(t.terminal_id) AS window_count, m.create_time, m.update_time "
                        + "FROM clearing_merchant m LEFT JOIN clearing_merchant_terminal t "
                        + "ON t.merchant_id = m.merchant_id AND t.status = 'ACTIVE' "
                        + "WHERE (? = '' OR m.merchant_id LIKE ? OR m.name LIKE ? OR m.category LIKE ? OR m.area LIKE ?) "
                        + "GROUP BY m.merchant_id, m.name, m.category, m.area, m.status, m.create_time, m.update_time "
                        + "ORDER BY m.create_time DESC, m.merchant_id DESC LIMIT ? OFFSET ?",
                (rs, row) -> new ClearingMerchantVO(rs.getString("merchant_id"), rs.getString("name"),
                        rs.getString("category"), rs.getString("area"), rs.getString("status"),
                        rs.getLong("window_count"), rs.getTimestamp("create_time").toInstant(),
                        rs.getTimestamp("update_time").toInstant()),
                term, pattern, pattern, pattern, pattern, size, (long) page * size);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM clearing_merchant "
                        + "WHERE (? = '' OR merchant_id LIKE ? OR name LIKE ? OR category LIKE ? OR area LIKE ?)",
                Long.class, term, pattern, pattern, pattern, pattern);
        return new ClearingMerchantPageVO(items, page, size, total == null ? 0 : total);
    }

    public ClearingMerchantVO find(String merchantId) {
        List<ClearingMerchantVO> rows = jdbc.query("SELECT m.merchant_id, m.name, m.category, m.area, m.status, "
                        + "COUNT(t.terminal_id) AS window_count, m.create_time, m.update_time "
                        + "FROM clearing_merchant m LEFT JOIN clearing_merchant_terminal t "
                        + "ON t.merchant_id = m.merchant_id AND t.status = 'ACTIVE' WHERE m.merchant_id = ? "
                        + "GROUP BY m.merchant_id, m.name, m.category, m.area, m.status, m.create_time, m.update_time",
                (rs, row) -> new ClearingMerchantVO(rs.getString("merchant_id"), rs.getString("name"),
                        rs.getString("category"), rs.getString("area"), rs.getString("status"),
                        rs.getLong("window_count"), rs.getTimestamp("create_time").toInstant(),
                        rs.getTimestamp("update_time").toInstant()), merchantId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public boolean exists(String merchantId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM clearing_merchant WHERE merchant_id = ?",
                Integer.class, merchantId);
        return count != null && count > 0;
    }

    public ClearingMerchantTerminalVO terminal(String tenantId, String terminalId) {
        List<ClearingMerchantTerminalVO> rows = jdbc.query("SELECT tenant_id, terminal_id, merchant_id, window_name, "
                        + "status, update_time FROM clearing_merchant_terminal WHERE tenant_id = ? AND terminal_id = ?",
                ClearingMerchantMapper::mapTerminal, tenantId, terminalId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public List<ClearingMerchantTerminalVO> terminals(String merchantId) {
        return jdbc.query("SELECT tenant_id, terminal_id, merchant_id, window_name, status, update_time "
                        + "FROM clearing_merchant_terminal WHERE merchant_id = ? ORDER BY tenant_id, terminal_id",
                ClearingMerchantMapper::mapTerminal, merchantId);
    }

    public void saveTerminal(String merchantId, String tenantId, String terminalId, String windowName,
            String operationId, String requestHash, String actor, String reason) {
        jdbc.update("INSERT INTO clearing_merchant_terminal (tenant_id, terminal_id, merchant_id, window_name, "
                        + "status, update_operation_id) VALUES (?, ?, ?, ?, 'ACTIVE', ?) "
                        + "ON DUPLICATE KEY UPDATE merchant_id = VALUES(merchant_id), window_name = VALUES(window_name), "
                        + "status = 'ACTIVE', update_operation_id = VALUES(update_operation_id), "
                        + "update_time = CURRENT_TIMESTAMP(6)",
                tenantId, terminalId, merchantId, windowName, operationId);
        insertAudit(operationId, requestHash, actor, "MERCHANT_TERMINAL_SAVED", "MERCHANT_TERMINAL",
                tenantId + "/" + terminalId, reason);
    }

    public void changeStatus(String merchantId, String status, String operationId, String requestHash, String actor,
            String reason) {
        jdbc.update("UPDATE clearing_merchant SET status = ?, update_time = CURRENT_TIMESTAMP(6) WHERE merchant_id = ?",
                status, merchantId);
        if ("PAUSED".equals(status)) {
            jdbc.update("UPDATE clearing_merchant_terminal SET status = 'PAUSED', "
                    + "update_time = CURRENT_TIMESTAMP(6) WHERE merchant_id = ? AND status = 'ACTIVE'", merchantId);
        }
        insertAudit(operationId, requestHash, actor, "MERCHANT_STATUS_CHANGED", "MERCHANT", merchantId, reason);
    }

    public ClearingAdminAuditRecordVO auditByOperation(String operationId) {
        List<ClearingAdminAuditRecordVO> rows = jdbc.query("SELECT audit_id, operation_id, actor_subject, action, "
                        + "entity_type, entity_id, reason, outcome, CAST(NULL AS CHAR(256)) AS approver_subject, "
                        + "CAST(NULL AS CHAR(2000)) AS approver_comment, create_time FROM clearing_admin_audit "
                        + "WHERE operation_id = ?",
                ClearingMerchantMapper::mapAudit, operationId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public com.onecard.clearing.vo.ClearingAdminAuditPageVO auditPage(int page, int size) {
        List<ClearingAdminAuditRecordVO> items = jdbc.query("SELECT audit_id, operation_id, actor_subject, action, "
                        + "entity_type, entity_id, reason, outcome, approver_subject, approver_comment, create_time "
                        + "FROM (SELECT audit_id, operation_id, actor_subject, action, entity_type, entity_id, reason, "
                        + "outcome, CAST(NULL AS CHAR(256)) AS approver_subject, CAST(NULL AS CHAR(2000)) AS approver_comment, "
                        + "create_time FROM clearing_admin_audit UNION ALL "
                        + "SELECT review_id AS audit_id, review_id AS operation_id, reviewer_subject AS actor_subject, "
                        + "CONCAT('DIFFERENCE_', disposition) AS action, record_type AS entity_type, difference_id AS entity_id, "
                        + "reviewer_comment AS reason, review_status AS outcome, approver_subject, approver_comment, "
                        + "create_time FROM reconciliation_difference_review) audit_records "
                        + "ORDER BY create_time DESC, audit_id DESC LIMIT ? OFFSET ?",
                ClearingMerchantMapper::mapAudit, size, (long) page * size);
        Long total = jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM clearing_admin_audit) + "
                + "(SELECT COUNT(*) FROM reconciliation_difference_review)", Long.class);
        return new com.onecard.clearing.vo.ClearingAdminAuditPageVO(items, page, size, total == null ? 0 : total);
    }

    private void insertAudit(String operationId, String requestHash, String actor, String action, String entityType,
            String entityId, String reason) {
        jdbc.update("INSERT INTO clearing_admin_audit (audit_id, operation_id, request_hash, actor_subject, action, "
                        + "entity_type, entity_id, reason, outcome) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'SUCCESS')",
                UUID.randomUUID().toString(), operationId, requestHash, actor, action, entityType, entityId, reason);
    }

    private static ClearingMerchantTerminalVO mapTerminal(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new ClearingMerchantTerminalVO(rs.getString("tenant_id"), rs.getString("terminal_id"),
                rs.getString("merchant_id"), rs.getString("window_name"), rs.getString("status"),
                rs.getTimestamp("update_time").toInstant());
    }

    private static ClearingAdminAuditRecordVO mapAudit(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new ClearingAdminAuditRecordVO(UUID.fromString(rs.getString("audit_id")), rs.getString("operation_id"),
                rs.getString("actor_subject"), rs.getString("action"), rs.getString("entity_type"),
                rs.getString("entity_id"), rs.getString("reason"), rs.getString("outcome"),
                rs.getString("approver_subject"), rs.getString("approver_comment"),
                rs.getTimestamp("create_time").toInstant());
    }

    public record Operation(String requestHash, String action, String entityType, String entityId) {
    }
}
