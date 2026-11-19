package com.onecard.account.mapper;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

public class AccountReviewHoldMapper {
    private final JdbcTemplate jdbc;

    public AccountReviewHoldMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public BigDecimal heldAmount(UUID reservationId) {
        return jdbc.query("SELECT amount FROM account_review_hold WHERE reservation_id = ? FOR UPDATE",
                        (rs, row) -> rs.getBigDecimal(1), reservationId.toString()).stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public void insert(String operationId, UUID reservationId, String sourceRef, BigDecimal amount) {
        jdbc.update("INSERT INTO account_review_hold (operation_id, reservation_id, source_ref, amount) VALUES (?, ?, ?, ?)",
                operationId, reservationId.toString(), sourceRef, amount);
    }
}
