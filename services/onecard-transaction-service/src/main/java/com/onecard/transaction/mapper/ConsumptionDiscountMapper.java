package com.onecard.transaction.mapper;

import com.onecard.transaction.entity.ConsumptionDiscountQuote;
import com.onecard.transaction.entity.ConsumptionDiscountRule;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ConsumptionDiscountMapper {
    private static final String RULE_COLUMNS =
            "rule_id, rule_name, pay_percent, exclusive_rule, starts_at, ends_at, created_at, created_by, retired_at, "
                    + "reduction_amount, minimum_spend, window_days";
    private final JdbcTemplate jdbc;

    public ConsumptionDiscountMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void lockRuleChanges() {
        jdbc.queryForObject("SELECT lock_id FROM consumption_discount_lock WHERE lock_id = 1 FOR UPDATE", Integer.class);
    }

    public ConsumptionDiscountRule findRule(UUID id) {
        return jdbc.query("SELECT " + RULE_COLUMNS + " FROM consumption_discount_rule WHERE rule_id = ?",
                ConsumptionDiscountMapper::rule, id.toString()).stream().findFirst().orElse(null);
    }

    public List<ConsumptionDiscountRule> list(int size, int offset) {
        return jdbc.query("SELECT " + RULE_COLUMNS + " FROM consumption_discount_rule "
                + "ORDER BY created_at DESC, rule_id DESC LIMIT ? OFFSET ?", ConsumptionDiscountMapper::rule, size, offset);
    }

    public long count() {
        return jdbc.queryForObject("SELECT COUNT(1) FROM consumption_discount_rule", Long.class);
    }

    public boolean hasExclusiveOverlap(Instant start, Instant end, Instant publishedAt) {
        Instant effectiveStart = start.isAfter(publishedAt) ? start : publishedAt;
        String sql = "SELECT COUNT(1) FROM consumption_discount_rule WHERE exclusive_rule = TRUE "
                + "AND retired_at IS NULL AND (ends_at IS NULL OR ends_at > ?)";
        Long count = end == null ? jdbc.queryForObject(sql, Long.class, timestamp(effectiveStart))
                : jdbc.queryForObject(sql + " AND starts_at < ?", Long.class, timestamp(effectiveStart), timestamp(end));
        return count != null && count > 0;
    }

    public List<ConsumptionDiscountRule> activeAt(Instant at) {
        Timestamp time = timestamp(at);
        return jdbc.query("SELECT " + RULE_COLUMNS + " FROM consumption_discount_rule r WHERE starts_at <= ? "
                        + "AND (ends_at IS NULL OR ends_at > ?) "
                        + "AND EXISTS (SELECT 1 FROM consumption_discount_status s "
                        + "WHERE s.rule_id = r.rule_id AND s.enabled = TRUE AND s.create_time <= ? "
                        + "AND NOT EXISTS (SELECT 1 FROM consumption_discount_status later "
                        + "WHERE later.rule_id = s.rule_id AND later.create_time <= ? "
                        + "AND (later.create_time > s.create_time OR (later.create_time = s.create_time AND later.enabled = FALSE)))) "
                        + "ORDER BY exclusive_rule DESC, rule_id ASC",
                ConsumptionDiscountMapper::rule, time, time, time, time);
    }

    public void insertRule(ConsumptionDiscountRule rule) {
        jdbc.update("INSERT INTO consumption_discount_rule (rule_id, rule_name, pay_percent, exclusive_rule, "
                        + "starts_at, ends_at, created_at, created_by, retired_at, reduction_amount, minimum_spend, window_days) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                rule.id().toString(), rule.name(), rule.payPercent(), rule.exclusive(), timestamp(rule.startsAt()),
                timestamp(rule.endsAt()), timestamp(rule.createdAt()), rule.createdBy(), timestamp(rule.retiredAt()),
                rule.reductionAmount(), rule.minimumSpend(), rule.windowDays());
    }

    public void updateStatus(UUID id, String actor, Instant retiredAt) {
        jdbc.update("UPDATE consumption_discount_rule SET retired_at = ?, retired_by = ? WHERE rule_id = ?",
                timestamp(retiredAt), retiredAt == null ? null : actor, id.toString());
    }

    public StatusChange findStatusChange(String operationId) {
        return jdbc.query("SELECT rule_id, enabled, actor_id FROM consumption_discount_status WHERE operation_id = ?",
                (rs, row) -> new StatusChange(UUID.fromString(rs.getString("rule_id")), rs.getBoolean("enabled"),
                        rs.getString("actor_id")), operationId).stream().findFirst().orElse(null);
    }

    public Instant lastStatusChange(UUID id) {
        return instant(jdbc.queryForObject("SELECT MAX(create_time) FROM consumption_discount_status WHERE rule_id = ?",
                Timestamp.class, id.toString()));
    }

    public void recordStatusChange(String operationId, UUID id, boolean enabled, String actor, Instant at) {
        jdbc.update("INSERT INTO consumption_discount_status (operation_id, rule_id, enabled, actor_id, create_time) "
                + "VALUES (?, ?, ?, ?, ?)", operationId, id.toString(), enabled, actor, timestamp(at));
    }

    public record StatusChange(UUID ruleId, boolean enabled, String actor) { }

    public ConsumptionDiscountQuote findQuote(String operationId) {
        return jdbc.query("SELECT operation_id, original_amount, discounted_amount, rule_id "
                        + "FROM consumption_discount_quote WHERE operation_id = ?",
                (rs, row) -> {
                    String ruleId = rs.getString("rule_id");
                    return new ConsumptionDiscountQuote(rs.getString("operation_id"), rs.getBigDecimal("original_amount"),
                            rs.getBigDecimal("discounted_amount"), ruleId == null ? null : UUID.fromString(ruleId));
                }, operationId).stream().findFirst().orElse(null);
    }

    public void insertQuote(ConsumptionDiscountQuote quote) {
        jdbc.update("INSERT INTO consumption_discount_quote (operation_id, original_amount, discounted_amount, rule_id) "
                        + "VALUES (?, ?, ?, ?)", quote.operationId(), quote.originalAmount(), quote.discountedAmount(),
                quote.ruleId() == null ? null : quote.ruleId().toString());
    }

    private static ConsumptionDiscountRule rule(ResultSet rs, int row) throws SQLException {
        return new ConsumptionDiscountRule(UUID.fromString(rs.getString("rule_id")), rs.getString("rule_name"),
                rs.getBigDecimal("pay_percent"), rs.getBoolean("exclusive_rule"), instant(rs.getTimestamp("starts_at")),
                instant(rs.getTimestamp("ends_at")), instant(rs.getTimestamp("created_at")), rs.getString("created_by"),
                instant(rs.getTimestamp("retired_at")), rs.getBigDecimal("reduction_amount"), rs.getBigDecimal("minimum_spend"),
                rs.getObject("window_days", Integer.class));
    }

    private static Timestamp timestamp(Instant value) {
        return value == null ? null : Timestamp.from(value);
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }
}
