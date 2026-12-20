package com.onecard.account.mapper;

import com.onecard.account.api.dto.AccountStatus;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.vo.AdminAccountSummaryVO;
import com.onecard.account.vo.AdminAccountVO;
import com.onecard.account.vo.AdminAuditRecordVO;
import com.onecard.account.vo.AdminCardVO;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AccountAdminMapper {
    private final JdbcTemplate jdbc;

    public AccountAdminMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<AdminAccountVO> findAccounts(String search, AccountStatus status, int limit, long offset) {
        StringBuilder sql = new StringBuilder("SELECT a.account_id, a.subject_source, a.subject_ref, a.status, a.currency, ")
                .append("b.book_balance, b.available_balance, b.reserved_balance, COUNT(ac.card_id) AS card_count, ")
                .append("a.created_at FROM account_record a JOIN account_balance b ON b.account_id = a.account_id ")
                .append("LEFT JOIN account_card ac ON ac.account_id = a.account_id WHERE 1 = 1");
        List<Object> parameters = accountFilters(sql, search, status);
        sql.append(" GROUP BY a.account_id, a.subject_source, a.subject_ref, a.status, a.currency, ")
                .append("b.book_balance, b.available_balance, b.reserved_balance, a.created_at ")
                .append("ORDER BY a.created_at DESC, a.account_id DESC LIMIT ? OFFSET ?");
        parameters.add(limit);
        parameters.add(offset);
        return jdbc.query(sql.toString(),
                (rs, row) -> new AdminAccountVO(UUID.fromString(rs.getString("account_id")),
                        rs.getString("subject_source"), rs.getString("subject_ref"),
                        AccountStatus.valueOf(rs.getString("status")), CurrencyCode.valueOf(rs.getString("currency")),
                        amount(rs.getBigDecimal("book_balance")), amount(rs.getBigDecimal("available_balance")),
                        amount(rs.getBigDecimal("reserved_balance")), rs.getInt("card_count"),
                        rs.getTimestamp("created_at").toInstant()), parameters.toArray());
    }

    public long countAccounts(String search, AccountStatus status) {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM account_record a WHERE 1 = 1");
        List<Object> parameters = accountFilters(sql, search, status);
        Long count = jdbc.queryForObject(sql.toString(), Long.class, parameters.toArray());
        return count == null ? 0 : count;
    }

    public List<AdminCardVO> findCards(UUID accountId) {
        return jdbc.query("SELECT c.card_id, c.issuer, c.status FROM card_record c "
                        + "JOIN account_card ac ON ac.card_id = c.card_id WHERE ac.account_id = ? "
                        + "ORDER BY c.card_id",
                (rs, row) -> new AdminCardVO(UUID.fromString(rs.getString("card_id")), rs.getString("issuer"),
                        rs.getString("status")), accountId.toString());
    }

    public AdminAccountSummaryVO summary() {
        return jdbc.queryForObject("SELECT COUNT(*) AS total_accounts, "
                        + "SUM(CASE WHEN a.status = 'ACTIVE' THEN 1 ELSE 0 END) AS active_accounts, "
                        + "SUM(CASE WHEN a.status = 'FROZEN' THEN 1 ELSE 0 END) AS frozen_accounts, "
                        + "SUM(CASE WHEN a.status = 'CLOSED' THEN 1 ELSE 0 END) AS closed_accounts, "
                        + "COALESCE(SUM(b.available_balance), 0) AS total_available_balance "
                        + "FROM account_record a JOIN account_balance b ON b.account_id = a.account_id",
                (rs, row) -> new AdminAccountSummaryVO(rs.getLong("total_accounts"), rs.getLong("active_accounts"),
                        rs.getLong("frozen_accounts"), rs.getLong("closed_accounts"),
                        amount(rs.getBigDecimal("total_available_balance"))));
    }

    public List<AdminAuditRecordVO> findAuditRecords(int limit, long offset) {
        return jdbc.query("SELECT audit_id, operation_id, actor_service, action, entity_type, entity_id, reason, "
                        + "outcome, trace_id, occurred_at FROM account_audit "
                        + "ORDER BY occurred_at DESC, audit_id DESC LIMIT ? OFFSET ?",
                (rs, row) -> new AdminAuditRecordVO(UUID.fromString(rs.getString("audit_id")),
                        rs.getString("operation_id"), rs.getString("actor_service"), rs.getString("action"),
                        rs.getString("entity_type"), UUID.fromString(rs.getString("entity_id")),
                        rs.getString("reason"), rs.getString("outcome"), rs.getString("trace_id"),
                        rs.getTimestamp("occurred_at").toInstant()), limit, offset);
    }

    public long countAuditRecords() {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM account_audit", Long.class);
        return count == null ? 0 : count;
    }

    private static List<Object> accountFilters(StringBuilder sql, String search, AccountStatus status) {
        List<Object> parameters = new ArrayList<>();
        if (search != null && !search.isBlank()) {
            String pattern = "%" + search.trim() + "%";
            sql.append(" AND (a.account_id LIKE ? OR a.subject_source LIKE ? OR a.subject_ref LIKE ?)");
            parameters.add(pattern);
            parameters.add(pattern);
            parameters.add(pattern);
        }
        if (status != null) {
            sql.append(" AND a.status = ?");
            parameters.add(status.name());
        }
        return parameters;
    }

    private static String amount(BigDecimal value) {
        return value == null ? BigDecimal.ZERO.setScale(2).toPlainString() : value.setScale(2).toPlainString();
    }
}
