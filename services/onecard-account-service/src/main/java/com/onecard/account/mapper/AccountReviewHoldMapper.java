package com.onecard.account.mapper;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AccountReviewHoldMapper {
    private final JdbcTemplate jdbc;

    public AccountReviewHoldMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public BigDecimal heldAmount(UUID reservationId) {
        return jdbc.query("SELECT amount FROM account_review_hold WHERE reservation_id = ? "
                        + "AND review_status IN ('PENDING', 'COMPENSATING') FOR UPDATE",
                        (rs, row) -> rs.getBigDecimal(1), reservationId.toString()).stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public void insert(String operationId, UUID reservationId, String sourceRef, BigDecimal amount) {
        jdbc.update("INSERT INTO account_review_hold (operation_id, reservation_id, source_ref, amount) VALUES (?, ?, ?, ?)",
                operationId, reservationId.toString(), sourceRef, amount);
    }

    public ReviewHold find(String operationId, boolean lock) {
        return jdbc.query("SELECT reservation_id, amount, review_status FROM account_review_hold WHERE operation_id = ?"
                        + (lock ? " FOR UPDATE" : ""),
                (rs, row) -> new ReviewHold(UUID.fromString(rs.getString(1)), rs.getBigDecimal(2), rs.getString(3)),
                operationId).stream().findFirst().orElse(null);
    }

    public int resolve(String operationId, String resolutionId, String status) {
        return jdbc.update("UPDATE account_review_hold SET review_status = ?, resolution_operation_id = ?, "
                        + "update_time = CURRENT_TIMESTAMP(6) WHERE operation_id = ? AND review_status = 'PENDING'",
                status, resolutionId, operationId);
    }

    public int compensate(String holdOperationId, String operationId, String evidenceRef, String evidenceSha256) {
        return jdbc.update("UPDATE account_review_hold SET review_status = 'COMPENSATED', compensation_operation_id = ?, "
                        + "compensation_evidence_ref = ?, compensation_evidence_sha256 = ?, update_time = CURRENT_TIMESTAMP(6) "
                        + "WHERE operation_id = ? AND review_status = 'COMPENSATING'",
                operationId, evidenceRef, evidenceSha256, holdOperationId);
    }

    public record ReviewHold(UUID reservationId, BigDecimal amount, String status) { }
}
