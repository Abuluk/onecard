package com.onecard.risk.mapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class RiskUsageMapper {

    private final JdbcTemplate jdbc;

    public RiskUsageMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public UsageRow accountSnapshot(UUID accountId, LocalDate day) {
        return jdbc.query("SELECT posted_amount, posted_count, reserved_amount, reserved_count FROM risk_usage_window "
                        + "WHERE subject_type = 'ACCOUNT' AND subject_id = ? AND window_date = ?",
                (rs, n) -> new UsageRow(rs.getBigDecimal(1), rs.getLong(2), rs.getBigDecimal(3), rs.getLong(4)),
                accountId.toString(), day).stream().findFirst()
                .orElseGet(() -> new UsageRow(BigDecimal.ZERO.setScale(2), 0, BigDecimal.ZERO.setScale(2), 0));
    }

    public UsageRow lock(String type, UUID subject, LocalDate day) {
        jdbc.update("INSERT INTO risk_usage_window (subject_type, subject_id, window_date) VALUES (?, ?, ?) "
                + "ON DUPLICATE KEY UPDATE update_time = update_time", type, subject.toString(), day);
        return jdbc.queryForObject("SELECT posted_amount, posted_count, reserved_amount, reserved_count FROM risk_usage_window "
                + "WHERE subject_type = ? AND subject_id = ? AND window_date = ? FOR UPDATE",
                (rs, n) -> new UsageRow(rs.getBigDecimal(1), rs.getLong(2), rs.getBigDecimal(3), rs.getLong(4)), type, subject.toString(), day);
    }

    public void incrementReserved(String type, UUID subject, LocalDate day, BigDecimal amount) {
        jdbc.update("UPDATE risk_usage_window SET reserved_amount = reserved_amount + ?, reserved_count = reserved_count + 1, "
                + "update_time = CURRENT_TIMESTAMP(6) WHERE subject_type = ? AND subject_id = ? AND window_date = ?", amount, type, subject.toString(), day);
    }

    public void moveReservedToPosted(String type, UUID subject, LocalDate day, BigDecimal amount) {
        jdbc.update("UPDATE risk_usage_window SET reserved_amount = reserved_amount - ?, reserved_count = reserved_count - 1, "
                + "posted_amount = posted_amount + ?, posted_count = posted_count + 1, update_time = CURRENT_TIMESTAMP(6) "
                + "WHERE subject_type = ? AND subject_id = ? AND window_date = ?", amount, amount, type, subject.toString(), day);
    }

    public void releaseReserved(String type, UUID subject, LocalDate day, BigDecimal amount) {
        jdbc.update("UPDATE risk_usage_window SET reserved_amount = reserved_amount - ?, reserved_count = reserved_count - 1, "
                + "update_time = CURRENT_TIMESTAMP(6) WHERE subject_type = ? AND subject_id = ? AND window_date = ?", amount, type, subject.toString(), day);
    }

    public record UsageRow(BigDecimal postedAmount, long postedCount, BigDecimal reservedAmount, long reservedCount) {
        public BigDecimal totalAmount() { return postedAmount.add(reservedAmount); }
        public long totalCount() { return postedCount + reservedCount; }
    }
}
