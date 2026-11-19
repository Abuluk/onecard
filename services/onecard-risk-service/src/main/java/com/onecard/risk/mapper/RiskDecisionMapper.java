package com.onecard.risk.mapper;

import com.onecard.risk.api.dto.EvaluateRiskDTO;
import com.onecard.risk.api.dto.RiskDecision;
import com.onecard.risk.api.dto.RiskDecisionVO;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class RiskDecisionMapper {

    private final JdbcTemplate jdbc;

    public RiskDecisionMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(EvaluateRiskDTO request, String digest, BigDecimal amount, Long version,
            RiskDecision decision, String reason, Instant transactionTime, boolean reserved) {
        jdbc.update("INSERT INTO risk_decision (operation_id, request_hash, account_id, card_id, amount, mode, decision, reason, "
                + "rule_version, transaction_time, usage_reserved) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                request.operationId(), digest, request.accountId().toString(), request.cardId().toString(), amount, request.mode().name(),
                decision.name(), reason, version, transactionTime, reserved);
    }

    public DecisionRow lock(String operationId) {
        List<DecisionRow> rows = jdbc.query("SELECT operation_id, request_hash, account_id, card_id, amount, decision, reason, "
                + "rule_version, transaction_time, usage_reserved FROM risk_decision WHERE operation_id = ? FOR UPDATE",
                (rs, n) -> new DecisionRow(rs.getString(1), rs.getString(2), UUID.fromString(rs.getString(3)),
                        UUID.fromString(rs.getString(4)), rs.getBigDecimal(5), RiskDecision.valueOf(rs.getString(6)),
                        rs.getString(7), rs.getObject(8, Long.class), rs.getTimestamp(9).toInstant(), rs.getBoolean(10)), operationId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public void updateOutcome(String operationId, RiskDecision decision, String reason, boolean reserved) {
        jdbc.update("UPDATE risk_decision SET decision = ?, reason = ?, usage_reserved = ?, update_time = CURRENT_TIMESTAMP(6) "
                + "WHERE operation_id = ?", decision.name(), reason, reserved, operationId);
    }

    public void replaceUnavailable(String operationId, Long version, RiskDecision decision, String reason, boolean reserved) {
        jdbc.update("UPDATE risk_decision SET rule_version = ?, decision = ?, reason = ?, usage_reserved = ?, "
                + "update_time = CURRENT_TIMESTAMP(6) WHERE operation_id = ? AND decision = 'UNAVAILABLE'",
                version, decision.name(), reason, reserved, operationId);
    }

    public record DecisionRow(String operationId, String requestHash, UUID accountId, UUID cardId, BigDecimal amount,
            RiskDecision decision, String reason, Long ruleVersion, Instant transactionTime, boolean usageReserved) {
        public RiskDecisionVO view() {
            return new RiskDecisionVO(operationId, decision, reason, ruleVersion == null ? 0 : ruleVersion,
                    transactionTime, usageReserved);
        }
    }
}
