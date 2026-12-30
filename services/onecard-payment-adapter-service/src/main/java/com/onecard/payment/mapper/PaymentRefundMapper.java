package com.onecard.payment.mapper;

import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.api.dto.PaymentRefundDTO;
import com.onecard.payment.api.dto.PaymentRefundStatus;
import com.onecard.payment.entity.PaymentRefund;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PaymentRefundMapper {
    private static final String COLUMNS = "refund_id, payment_id, refund_request_no, amount, currency, refund_status, "
            + "account_status, channel_refund_no, failure_code, reason, create_time, update_time, closure_refund";
    private final JdbcTemplate jdbc;

    public PaymentRefundMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(PaymentRefundDTO request, Instant now) {
        insert(request, now, false);
    }

    public void insert(PaymentRefundDTO request, Instant now, boolean closureRefund) {
        jdbc.update("INSERT INTO payment_refund (refund_id, payment_id, refund_request_no, amount, currency, "
                        + "refund_status, account_status, reason, create_time, update_time, closure_refund) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                request.refundId().toString(), request.paymentId().toString(), request.refundRequestNo(),
                new BigDecimal(request.amount()), request.currency().name(), PaymentRefundStatus.REFUND_REQUESTED.name(),
                PaymentAccountStatus.NOT_SUBMITTED.name(), request.reason(), Timestamp.from(now), Timestamp.from(now), closureRefund);
    }

    public void lockRegistration() {
        jdbc.queryForObject("SELECT lock_id FROM payment_refund_registration_lock WHERE lock_id = 1 FOR UPDATE", Integer.class);
    }

    public boolean hasPendingRefund(UUID accountId, boolean onlyClosure) {
        String sql = "SELECT COUNT(1) FROM payment_refund r JOIN payment_intent p ON r.payment_id = p.payment_id "
                + "WHERE p.account_id = ? AND (r.refund_status NOT IN ('REFUND_FAILED', 'REVERSED') "
                + "OR (r.closure_refund = TRUE AND r.refund_status = 'REFUND_FAILED' AND r.account_status = 'UNKNOWN'))";
        if (onlyClosure) sql += " AND r.closure_refund = TRUE";
        return jdbc.queryForObject(sql, Long.class, accountId.toString()) > 0;
    }

    public PaymentRefund find(UUID refundId) {
        List<PaymentRefund> rows = jdbc.query("SELECT " + COLUMNS + " FROM payment_refund WHERE refund_id = ?",
                PaymentRefundMapper::map, refundId.toString());
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public PaymentRefund findByRequest(UUID paymentId, String refundRequestNo) {
        List<PaymentRefund> rows = jdbc.query("SELECT " + COLUMNS + " FROM payment_refund "
                        + "WHERE payment_id = ? AND refund_request_no = ?", PaymentRefundMapper::map,
                paymentId.toString(), refundRequestNo);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public List<PaymentRefund> findForReconciliation(List<UUID> paymentIds, Instant from, Instant to,
            Instant snapshotAt) {
        if (paymentIds.isEmpty()) return List.of();
        String placeholders = String.join(",", java.util.Collections.nCopies(paymentIds.size(), "?"));
        return jdbc.query("SELECT " + COLUMNS + " FROM payment_refund WHERE payment_id IN (" + placeholders
                        + ") AND update_time >= ? AND update_time < ? AND update_time <= ? "
                        + "ORDER BY payment_id, refund_id", PaymentRefundMapper::map,
                appendParameters(paymentIds, from, to, snapshotAt));
    }

    public BigDecimal totalRequested(UUID paymentId) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(amount), 0) FROM payment_refund "
                + "WHERE payment_id = ? AND refund_status <> 'REFUND_FAILED'", BigDecimal.class, paymentId.toString());
    }

    public PaymentRefundStatus aggregateStatus(UUID paymentId, BigDecimal paymentAmount) {
        List<RefundAmount> rows = jdbc.query("SELECT refund_status, amount FROM payment_refund WHERE payment_id = ?",
                (rs, row) -> new RefundAmount(PaymentRefundStatus.valueOf(rs.getString("refund_status")),
                        rs.getBigDecimal("amount")), paymentId.toString());
        if (rows.isEmpty()) return PaymentRefundStatus.NOT_REQUESTED;
        if (rows.stream().anyMatch(row -> row.status() == PaymentRefundStatus.REFUND_UNKNOWN)) {
            return PaymentRefundStatus.REFUND_UNKNOWN;
        }
        if (rows.stream().anyMatch(row -> row.status() == PaymentRefundStatus.REFUND_PENDING)) {
            return PaymentRefundStatus.REFUND_PENDING;
        }
        if (rows.stream().anyMatch(row -> row.status() == PaymentRefundStatus.REFUND_SUBMITTED)) {
            return PaymentRefundStatus.REFUND_SUBMITTED;
        }
        if (rows.stream().anyMatch(row -> row.status() == PaymentRefundStatus.REFUND_REQUESTED)) {
            return PaymentRefundStatus.REFUND_REQUESTED;
        }
        if (rows.stream().anyMatch(row -> row.status() == PaymentRefundStatus.REFUND_SUCCEEDED)) {
            return PaymentRefundStatus.REFUND_SUCCEEDED;
        }
        BigDecimal reversedAmount = rows.stream()
                .filter(row -> row.status() == PaymentRefundStatus.REVERSED)
                .map(RefundAmount::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (reversedAmount.compareTo(paymentAmount) >= 0) return PaymentRefundStatus.REVERSED;
        if (reversedAmount.signum() > 0) return PaymentRefundStatus.REFUND_SUCCEEDED;
        return PaymentRefundStatus.REFUND_FAILED;
    }

    public List<PaymentRefund> nextForProvider(Instant staleSubmissionBefore, int limit) {
        return jdbc.query("SELECT " + COLUMNS + " FROM payment_refund "
                        + "WHERE (refund_status = 'REFUND_REQUESTED' AND (closure_refund = FALSE OR update_time <= ?)) "
                        + "OR (refund_status IN ('REFUND_PENDING', 'REFUND_SUCCEEDED', 'REFUND_UNKNOWN') AND update_time <= ?) "
                        + "OR (refund_status = 'REFUND_SUBMITTED' AND update_time <= ?) "
                        + "OR (closure_refund = TRUE AND refund_status = 'REFUND_FAILED' AND account_status = 'UNKNOWN' AND update_time <= ?) "
                        + "ORDER BY update_time ASC, refund_id ASC LIMIT ?", PaymentRefundMapper::map,
                Timestamp.from(staleSubmissionBefore), Timestamp.from(staleSubmissionBefore),
                Timestamp.from(staleSubmissionBefore), Timestamp.from(staleSubmissionBefore), limit);
    }

    public boolean claimProviderAttempt(UUID refundId, PaymentRefundStatus expected, Instant staleSubmissionBefore,
            Instant now) {
        if (expected == PaymentRefundStatus.REFUND_SUBMITTED) {
            return jdbc.update("UPDATE payment_refund SET update_time = ? WHERE refund_id = ? "
                            + "AND refund_status = 'REFUND_SUBMITTED' AND update_time <= ?",
                    Timestamp.from(now), refundId.toString(), Timestamp.from(staleSubmissionBefore)) == 1;
        }
        return jdbc.update("UPDATE payment_refund SET refund_status = 'REFUND_SUBMITTED', update_time = ? "
                        + "WHERE refund_id = ? AND refund_status = ?", Timestamp.from(now), refundId.toString(),
                expected.name()) == 1;
    }

    public boolean updateOutcome(UUID refundId, PaymentRefundStatus status, PaymentAccountStatus accountStatus,
            String channelRefundNo, String failureCode, Instant now) {
        return jdbc.update("UPDATE payment_refund SET refund_status = ?, account_status = ?, channel_refund_no = COALESCE(?, channel_refund_no), "
                        + "failure_code = ?, update_time = ? WHERE refund_id = ?", status.name(), accountStatus.name(),
                channelRefundNo, failureCode, Timestamp.from(now), refundId.toString()) == 1;
    }

    public void rejectClosurePreparation(UUID refundId, String code, Instant now) {
        jdbc.update("UPDATE payment_refund SET refund_status = 'REFUND_FAILED', failure_code = ?, update_time = ? "
                        + "WHERE refund_id = ? AND refund_status = 'REFUND_REQUESTED'",
                code, Timestamp.from(now), refundId.toString());
    }

    private static PaymentRefund map(java.sql.ResultSet rs, int rowNumber) throws java.sql.SQLException {
        return new PaymentRefund(UUID.fromString(rs.getString("refund_id")), UUID.fromString(rs.getString("payment_id")),
                rs.getString("refund_request_no"), rs.getBigDecimal("amount"),
                PaymentCreditCurrency.valueOf(rs.getString("currency")),
                PaymentRefundStatus.valueOf(rs.getString("refund_status")),
                PaymentAccountStatus.valueOf(rs.getString("account_status")), rs.getString("channel_refund_no"),
                rs.getString("failure_code"), rs.getString("reason"), rs.getTimestamp("create_time").toInstant(),
                rs.getTimestamp("update_time").toInstant(), rs.getBoolean("closure_refund"));
    }

    private static Object[] appendParameters(List<UUID> paymentIds, Instant from, Instant to, Instant snapshotAt) {
        Object[] parameters = new Object[paymentIds.size() + 3];
        for (int index = 0; index < paymentIds.size(); index++) {
            parameters[index] = paymentIds.get(index).toString();
        }
        parameters[paymentIds.size()] = Timestamp.from(from);
        parameters[paymentIds.size() + 1] = Timestamp.from(to);
        parameters[paymentIds.size() + 2] = Timestamp.from(snapshotAt);
        return parameters;
    }

    private record RefundAmount(PaymentRefundStatus status, BigDecimal amount) {
    }
}
