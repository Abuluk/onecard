package com.onecard.payment.mapper;

import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.api.dto.PaymentRefundStatus;
import com.onecard.payment.dto.AdminPaymentRefundQuery;
import com.onecard.payment.dto.AdminRefundablePaymentQuery;
import com.onecard.payment.vo.AdminRefundablePaymentVO;
import com.onecard.payment.vo.AdminPaymentRefundVO;
import com.onecard.payment.vo.AdminPaymentSummaryVO;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PaymentAdminMapper {
    private final JdbcTemplate jdbc;

    public PaymentAdminMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<AdminPaymentRefundVO> findRefunds(AdminPaymentRefundQuery query) {
        StringBuilder sql = new StringBuilder("SELECT r.refund_id, r.payment_id, p.account_id, p.channel_id, "
                + "p.merchant_order_no, r.refund_request_no, r.amount, r.currency, r.refund_status, "
                + "r.account_status, r.channel_refund_no, r.failure_code, r.reason, r.create_time, r.update_time "
                + "FROM payment_refund r JOIN payment_intent p ON p.payment_id = r.payment_id WHERE 1 = 1");
        List<Object> parameters = new ArrayList<>();
        if (query.status() != null) {
            sql.append(" AND r.refund_status = ?");
            parameters.add(query.status().name());
        }
        sql.append(" ORDER BY r.create_time DESC, r.refund_id DESC LIMIT ? OFFSET ?");
        parameters.add(query.size());
        parameters.add((long) query.page() * query.size());
        return jdbc.query(sql.toString(), PaymentAdminMapper::mapRefund, parameters.toArray());
    }

    public List<AdminRefundablePaymentVO> findRefundablePayments(AdminRefundablePaymentQuery query) {
        StringBuilder sql = new StringBuilder("SELECT p.payment_id, p.account_id, p.channel_id, "
                + "p.merchant_order_no, p.amount, p.currency, p.create_time, "
                + "p.amount - COALESCE(SUM(r.amount), 0) AS refundable_amount "
                + "FROM payment_intent p LEFT JOIN payment_refund r ON r.payment_id = p.payment_id "
                + "AND r.refund_status <> 'REFUND_FAILED' "
                + "WHERE p.platform_status = 'SUCCEEDED' AND p.account_status = 'POSTED'");
        List<Object> parameters = new ArrayList<>();
        if (query.search() != null && !query.search().isBlank()) {
            String search = "%" + query.search().trim().toLowerCase(Locale.ROOT) + "%";
            sql.append(" AND (LOWER(p.payment_id) LIKE ? OR LOWER(p.account_id) LIKE ? "
                    + "OR LOWER(p.merchant_order_no) LIKE ? OR LOWER(p.channel_id) LIKE ?)");
            parameters.add(search);
            parameters.add(search);
            parameters.add(search);
            parameters.add(search);
        }
        sql.append(" GROUP BY p.payment_id, p.account_id, p.channel_id, p.merchant_order_no, "
                + "p.amount, p.currency, p.create_time "
                + "HAVING p.amount - COALESCE(SUM(r.amount), 0) > 0 "
                + "ORDER BY p.create_time DESC, p.payment_id DESC LIMIT ? OFFSET ?");
        parameters.add(query.size());
        parameters.add((long) query.page() * query.size());
        return jdbc.query(sql.toString(), PaymentAdminMapper::mapRefundablePayment, parameters.toArray());
    }

    public long countRefundablePayments(String search) {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM payment_intent p "
                + "WHERE p.platform_status = 'SUCCEEDED' AND p.account_status = 'POSTED' "
                + "AND p.amount > COALESCE((SELECT SUM(r.amount) FROM payment_refund r "
                + "WHERE r.payment_id = p.payment_id AND r.refund_status <> 'REFUND_FAILED'), 0)");
        List<Object> parameters = new ArrayList<>();
        if (search != null && !search.isBlank()) {
            String filter = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
            sql.append(" AND (LOWER(p.payment_id) LIKE ? OR LOWER(p.account_id) LIKE ? "
                    + "OR LOWER(p.merchant_order_no) LIKE ? OR LOWER(p.channel_id) LIKE ?)");
            parameters.add(filter);
            parameters.add(filter);
            parameters.add(filter);
            parameters.add(filter);
        }
        Long count = jdbc.queryForObject(sql.toString(), Long.class, parameters.toArray());
        return count == null ? 0 : count;
    }

    public AdminPaymentRefundVO findRefund(UUID refundId) {
        List<AdminPaymentRefundVO> rows = jdbc.query("SELECT r.refund_id, r.payment_id, p.account_id, p.channel_id, "
                        + "p.merchant_order_no, r.refund_request_no, r.amount, r.currency, r.refund_status, "
                        + "r.account_status, r.channel_refund_no, r.failure_code, r.reason, r.create_time, r.update_time "
                        + "FROM payment_refund r JOIN payment_intent p ON p.payment_id = r.payment_id "
                        + "WHERE r.refund_id = ?", PaymentAdminMapper::mapRefund, refundId.toString());
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public long countRefunds(PaymentRefundStatus status) {
        Long count = status == null
                ? jdbc.queryForObject("SELECT COUNT(*) FROM payment_refund", Long.class)
                : jdbc.queryForObject("SELECT COUNT(*) FROM payment_refund WHERE refund_status = ?",
                        Long.class, status.name());
        return count == null ? 0 : count;
    }

    public AdminPaymentSummaryVO summary(Instant from, Instant to) {
        PaymentSummary totals = jdbc.queryForObject("SELECT COUNT(*) AS succeeded_count, COALESCE(SUM(amount), 0) AS succeeded_amount "
                        + "FROM payment_intent WHERE platform_status = 'SUCCEEDED' AND create_time >= ? AND create_time < ?",
                (rs, row) -> new PaymentSummary(rs.getLong("succeeded_count"), rs.getBigDecimal("succeeded_amount")),
                Timestamp.from(from), Timestamp.from(to));
        return new AdminPaymentSummaryVO(totals.count(), totals.amount().setScale(2).toPlainString(),
                countRefundsAwaiting());
    }

    private long countRefundsAwaiting() {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM payment_refund WHERE refund_status IN "
                + "('REFUND_REQUESTED', 'REFUND_PENDING', 'REFUND_SUBMITTED', 'REFUND_UNKNOWN', 'REFUND_SUCCEEDED')",
                Long.class);
        return count == null ? 0 : count;
    }

    private static AdminPaymentRefundVO mapRefund(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new AdminPaymentRefundVO(UUID.fromString(rs.getString("refund_id")),
                UUID.fromString(rs.getString("payment_id")), UUID.fromString(rs.getString("account_id")),
                rs.getString("channel_id"), rs.getString("merchant_order_no"), rs.getString("refund_request_no"),
                rs.getBigDecimal("amount").toPlainString(), PaymentCreditCurrency.valueOf(rs.getString("currency")),
                PaymentRefundStatus.valueOf(rs.getString("refund_status")),
                PaymentAccountStatus.valueOf(rs.getString("account_status")), rs.getString("channel_refund_no"),
                rs.getString("failure_code"), rs.getString("reason"), rs.getTimestamp("create_time").toInstant(),
                rs.getTimestamp("update_time").toInstant());
    }

    private static AdminRefundablePaymentVO mapRefundablePayment(java.sql.ResultSet rs, int row)
            throws java.sql.SQLException {
        return new AdminRefundablePaymentVO(UUID.fromString(rs.getString("payment_id")),
                UUID.fromString(rs.getString("account_id")), rs.getString("channel_id"),
                rs.getString("merchant_order_no"), rs.getBigDecimal("amount").toPlainString(),
                rs.getBigDecimal("refundable_amount").toPlainString(),
                PaymentCreditCurrency.valueOf(rs.getString("currency")),
                rs.getTimestamp("create_time").toInstant());
    }

    private record PaymentSummary(long count, BigDecimal amount) {
    }
}
