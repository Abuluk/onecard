package com.onecard.risk.mapper;

import com.onecard.risk.api.dto.PublishRiskRulesDTO;
import com.onecard.risk.api.dto.RiskRuleVersionVO;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class RiskRuleMapper {
    private final JdbcTemplate jdbc;

    public RiskRuleMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Long lockHead() {
        return jdbc.queryForObject("SELECT version_id FROM risk_rule_head WHERE head_id = 1 FOR UPDATE", Long.class);
    }

    public long nextVersion() {
        return jdbc.queryForObject("SELECT COALESCE(MAX(version_id), 0) + 1 FROM risk_rule_version", Long.class);
    }

    public void insert(long version, Long previous, PublishRiskRulesDTO rule, String actor, String reason) {
        jdbc.update("INSERT INTO risk_rule_version (version_id, previous_version_id, account_single, account_daily, "
                + "account_count, card_single, card_daily, card_count, actor_id, change_reason) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", version, previous, rule.accountSingle(), rule.accountDaily(),
                rule.accountCount(), rule.cardSingle(), rule.cardDaily(), rule.cardCount(), actor, reason);
    }

    public void setHead(long version) {
        jdbc.update("UPDATE risk_rule_head SET version_id = ?, update_time = CURRENT_TIMESTAMP(6) WHERE head_id = 1", version);
    }

    public RuleRow current() {
        List<RuleRow> rows = jdbc.query("SELECT r.version_id, r.account_single, r.account_daily, r.account_count, r.card_single, "
                + "r.card_daily, r.card_count FROM risk_rule_version r JOIN risk_rule_head h ON h.version_id = r.version_id "
                + "WHERE h.head_id = 1", this::row);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public RuleRow find(long version) {
        List<RuleRow> rows = jdbc.query("SELECT version_id, account_single, account_daily, account_count, card_single, card_daily, card_count "
                + "FROM risk_rule_version WHERE version_id = ?", this::row, version);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public RiskRuleVersionVO view(long version) {
        return jdbc.queryForObject("SELECT r.version_id, r.previous_version_id, r.account_single, r.account_daily, r.account_count, r.card_single, "
                        + "r.card_daily, r.card_count, r.actor_id, r.change_reason, r.create_time, h.version_id "
                        + "FROM risk_rule_version r LEFT JOIN risk_rule_head h ON h.head_id = 1 AND h.version_id = r.version_id WHERE r.version_id = ?",
                (rs, n) -> new RiskRuleVersionVO(rs.getLong(1), rs.getObject(2, Long.class), rs.getBigDecimal(3), rs.getBigDecimal(4),
                        rs.getLong(5), rs.getBigDecimal(6), rs.getBigDecimal(7), rs.getLong(8), rs.getString(9), rs.getString(10),
                        rs.getTimestamp(11).toInstant(), rs.getObject(12) != null), version);
    }

    public List<RiskRuleVersionVO> list(int size, int offset) {
        return jdbc.query("SELECT r.version_id, r.previous_version_id, r.account_single, r.account_daily, r.account_count, "
                        + "r.card_single, r.card_daily, r.card_count, r.actor_id, r.change_reason, r.create_time, h.version_id "
                        + "FROM risk_rule_version r LEFT JOIN risk_rule_head h ON h.head_id = 1 AND h.version_id = r.version_id "
                        + "ORDER BY CASE WHEN h.version_id IS NULL THEN 1 ELSE 0 END, r.version_id DESC LIMIT ? OFFSET ?",
                (rs, n) -> new RiskRuleVersionVO(rs.getLong(1), rs.getObject(2, Long.class), rs.getBigDecimal(3),
                        rs.getBigDecimal(4), rs.getLong(5), rs.getBigDecimal(6), rs.getBigDecimal(7), rs.getLong(8),
                        rs.getString(9), rs.getString(10), rs.getTimestamp(11).toInstant(), rs.getObject(12) != null),
                size, offset);
    }

    public long count() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM risk_rule_version", Long.class);
    }

    private RuleRow row(ResultSet rs, int n) throws SQLException {
        return new RuleRow(rs.getLong(1), rs.getBigDecimal(2), rs.getBigDecimal(3), rs.getLong(4),
                rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getLong(7));
    }

    public record RuleRow(long versionId, BigDecimal accountSingle, BigDecimal accountDaily, long accountCount,
            BigDecimal cardSingle, BigDecimal cardDaily, long cardCount) { }
}
