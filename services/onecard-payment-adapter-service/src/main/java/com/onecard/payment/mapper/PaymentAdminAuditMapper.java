package com.onecard.payment.mapper;

import com.onecard.payment.vo.PaymentAdminAuditRecordVO;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PaymentAdminAuditMapper {
    private final JdbcTemplate jdbc;

    public PaymentAdminAuditMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void record(String operationId, String actor, String action, String entityType, String entityId,
            String reason, String outcome, Instant occurredAt) {
        jdbc.update("INSERT INTO payment_admin_audit (audit_id, operation_id, actor, action, entity_type, "
                        + "entity_id, reason, outcome, trace_id, occurred_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID().toString(), operationId, actor, action, entityType, entityId, reason, outcome,
                MDC.get("traceId"), Timestamp.from(occurredAt));
    }

    public List<PaymentAdminAuditRecordVO> find(int limit, long offset) {
        return jdbc.query("SELECT audit_id, operation_id, actor, action, entity_type, entity_id, reason, outcome, "
                        + "trace_id, occurred_at FROM payment_admin_audit ORDER BY occurred_at DESC, audit_id DESC "
                        + "LIMIT ? OFFSET ?",
                (rs, row) -> new PaymentAdminAuditRecordVO(UUID.fromString(rs.getString("audit_id")),
                        rs.getString("operation_id"), rs.getString("actor"), rs.getString("action"),
                        rs.getString("entity_type"), rs.getString("entity_id"), rs.getString("reason"),
                        rs.getString("outcome"), rs.getString("trace_id"),
                        rs.getTimestamp("occurred_at").toInstant()), limit, offset);
    }

    public long count() {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM payment_admin_audit", Long.class);
        return count == null ? 0 : count;
    }
}
