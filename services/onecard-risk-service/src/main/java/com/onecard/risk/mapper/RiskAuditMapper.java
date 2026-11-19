package com.onecard.risk.mapper;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class RiskAuditMapper {
    private final JdbcTemplate jdbc;

    public RiskAuditMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(String operationId, String actor, String action, String entityType, String entityId,
            Long ruleVersion, String reason, String outcome, String traceId) {
        jdbc.update("INSERT INTO risk_audit (audit_id, operation_id, actor_id, action, entity_type, entity_id, rule_version, reason, outcome, trace_id) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", UUID.randomUUID().toString(), operationId, actor, action, entityType,
                entityId, ruleVersion, reason, outcome, traceId);
    }
}
