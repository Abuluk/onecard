package com.onecard.payment.mapper;

import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentChannelStatus;
import com.onecard.payment.api.dto.PaymentClearingStatus;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.api.dto.PaymentIntentDTO;
import com.onecard.payment.api.dto.PaymentPlatformStatus;
import com.onecard.payment.api.dto.PaymentRefundStatus;
import com.onecard.payment.entity.PaymentIntent;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotQuery;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PaymentIntentMapper {
    private static final String COLUMNS = "payment_id, operation_id, account_id, amount, currency, channel_id, "
            + "merchant_order_no, channel_order_no, platform_status, channel_status, account_status, refund_status, "
            + "clearing_status, account_journal_id, failure_code, request_digest, expires_at, payment_payload, create_time, update_time";
    private final JdbcTemplate jdbc;

    public PaymentIntentMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID paymentId, PaymentIntentDTO request, String digest, Instant now) {
        jdbc.update("INSERT INTO payment_intent (payment_id, operation_id, account_id, amount, currency, channel_id, "
                        + "merchant_order_no, platform_status, channel_status, account_status, refund_status, "
                        + "clearing_status, request_digest, expires_at, create_time, update_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                paymentId.toString(), request.operationId(), request.accountId().toString(), new BigDecimal(request.amount()),
                request.currency().name(), request.channelId(), request.merchantOrderNo(), PaymentPlatformStatus.CREATED.name(),
                PaymentChannelStatus.NOT_SUBMITTED.name(), PaymentAccountStatus.NOT_SUBMITTED.name(),
                PaymentRefundStatus.NOT_REQUESTED.name(), PaymentClearingStatus.UNMATCHED.name(), digest,
                Timestamp.from(request.expiresAt()), Timestamp.from(now), Timestamp.from(now));
    }

    public PaymentIntent findByOperationId(String operationId) {
        return find("WHERE operation_id = ?", operationId);
    }

    public PaymentIntent findById(UUID paymentId) {
        return find("WHERE payment_id = ?", paymentId.toString());
    }

    public List<PaymentIntent> findByAccountId(UUID accountId, int page, int size) {
        return jdbc.query("SELECT " + COLUMNS + " FROM payment_intent WHERE account_id = ? "
                        + "ORDER BY create_time DESC, payment_id DESC LIMIT ? OFFSET ?",
                PaymentIntentMapper::map, accountId.toString(), size, (long) page * size);
    }

    public long countByAccountId(UUID accountId) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM payment_intent WHERE account_id = ?", Long.class,
                accountId.toString());
        return count == null ? 0L : count;
    }

    public PaymentIntent findByChannelOrderNo(String channelId, String channelOrderNo) {
        List<PaymentIntent> rows = jdbc.query("SELECT " + COLUMNS + " FROM payment_intent "
                        + "WHERE channel_id = ? AND (channel_order_no = ? OR merchant_order_no = ?)",
                PaymentIntentMapper::map, channelId, channelOrderNo, channelOrderNo);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public ReconciliationSnapshotRead findForReconciliation(PaymentReconciliationSnapshotQuery query,
            int fetchSize) {
        Instant snapshotAt = query.snapshotAt() == null
                ? jdbc.queryForObject("SELECT CURRENT_TIMESTAMP(6)", Timestamp.class).toInstant()
                : query.snapshotAt();
        String cursorClause = query.afterPaymentId() == null ? "" : "AND p.payment_id > ? ";
        String sql = "SELECT " + COLUMNS + " FROM payment_intent p WHERE p.channel_id = ? "
                        + "AND p.platform_status = 'SUCCEEDED' AND ("
                        + "EXISTS (SELECT 1 FROM payment_channel_attempt a WHERE a.payment_id = p.payment_id "
                        + "AND a.request_type IN ('PAYMENT_CREATE', 'PAYMENT_QUERY') AND a.status = 'SUCCEEDED' "
                        + "AND a.response_time >= ? AND a.response_time < ? AND a.response_time <= ?) "
                        + "OR EXISTS (SELECT 1 FROM payment_refund r WHERE r.payment_id = p.payment_id "
                        + "AND r.update_time >= ? AND r.update_time < ? AND r.update_time <= ?)) "
                        + cursorClause + "ORDER BY p.payment_id LIMIT ?";
        List<Object> parameters = new java.util.ArrayList<>();
        parameters.add(query.channelId());
        parameters.add(Timestamp.from(query.from()));
        parameters.add(Timestamp.from(query.to()));
        parameters.add(Timestamp.from(snapshotAt));
        parameters.add(Timestamp.from(query.from()));
        parameters.add(Timestamp.from(query.to()));
        parameters.add(Timestamp.from(snapshotAt));
        if (query.afterPaymentId() != null) parameters.add(query.afterPaymentId().toString());
        parameters.add(fetchSize);
        List<PaymentIntent> payments = jdbc.query(sql, PaymentIntentMapper::map, parameters.toArray());
        return new ReconciliationSnapshotRead(snapshotAt, payments);
    }

    public PaymentIntent findForUpdate(UUID paymentId) {
        List<PaymentIntent> rows = jdbc.query("SELECT " + COLUMNS + " FROM payment_intent WHERE payment_id = ? FOR UPDATE",
                PaymentIntentMapper::map, paymentId.toString());
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public boolean claimSubmission(UUID paymentId, Instant now) {
        return jdbc.update("UPDATE payment_intent SET platform_status = 'SUBMITTING', channel_status = 'NOT_SUBMITTED', "
                        + "update_time = ? WHERE payment_id = ? AND platform_status = 'CREATED'",
                Timestamp.from(now), paymentId.toString()) == 1;
    }

    public List<UUID> nextProviderRecoveryBatch(Instant before, int limit) {
        return jdbc.query("SELECT p.payment_id FROM payment_intent p "
                        + "WHERE (p.platform_status IN ('SUBMITTING', 'PENDING', 'UNKNOWN') "
                        + "OR (p.platform_status = 'FAILED' AND p.failure_code LIKE '%ACQ.SYSTEM_ERROR')) "
                        + "AND p.update_time <= ? AND NOT EXISTS (SELECT 1 FROM payment_channel_attempt a "
                        + "WHERE a.payment_id = p.payment_id AND a.request_type = 'PAYMENT_QUERY' "
                        + "AND a.request_time > ?) ORDER BY p.update_time ASC, p.payment_id ASC LIMIT ?",
                (rs, row) -> UUID.fromString(rs.getString(1)), Timestamp.from(before), Timestamp.from(before), limit);
    }

    public List<UUID> nextAccountRecoveryBatch(int limit) {
        return jdbc.query("SELECT payment_id FROM payment_intent WHERE platform_status = 'SUCCEEDED' "
                        + "AND account_status = 'UNKNOWN' ORDER BY update_time ASC, payment_id ASC LIMIT ?",
                (rs, row) -> UUID.fromString(rs.getString(1)), limit);
    }

    public boolean updateChannelOutcome(UUID paymentId, String channelOrderNo, PaymentPlatformStatus platformStatus,
            PaymentChannelStatus channelStatus, String failureCode, Instant now) {
        return jdbc.update("UPDATE payment_intent SET channel_order_no = COALESCE(?, channel_order_no), "
                        + "platform_status = CASE WHEN platform_status = 'SUCCEEDED' THEN platform_status ELSE ? END, "
                        + "channel_status = CASE WHEN channel_status = 'SUCCEEDED' THEN channel_status ELSE ? END, "
                        + "failure_code = CASE WHEN platform_status = 'SUCCEEDED' THEN failure_code ELSE ? END, "
                        + "update_time = ? WHERE payment_id = ?",
                channelOrderNo, platformStatus.name(), channelStatus.name(), failureCode, Timestamp.from(now),
                paymentId.toString()) == 1;
    }

    public boolean updateAccountOutcome(UUID paymentId, PaymentAccountStatus accountStatus, UUID journalId,
            String failureCode, Instant now) {
        return jdbc.update("UPDATE payment_intent SET account_status = ?, account_journal_id = COALESCE(?, account_journal_id), "
                        + "failure_code = ?, update_time = ? WHERE payment_id = ?", accountStatus.name(),
                journalId == null ? null : journalId.toString(), failureCode, Timestamp.from(now), paymentId.toString()) == 1;
    }

    public boolean updateRefundStatus(UUID paymentId, PaymentRefundStatus refundStatus, Instant now) {
        return jdbc.update("UPDATE payment_intent SET refund_status = ?, update_time = ? WHERE payment_id = ?",
                refundStatus.name(), Timestamp.from(now), paymentId.toString()) == 1;
    }

    public boolean updateClearingStatus(UUID paymentId, PaymentClearingStatus status, Instant now) {
        return jdbc.update("UPDATE payment_intent SET clearing_status = ?, update_time = ? WHERE payment_id = ?",
                status.name(), Timestamp.from(now), paymentId.toString()) == 1;
    }

    public boolean updatePaymentPayload(UUID paymentId, String paymentPayload, Instant now) {
        return jdbc.update("UPDATE payment_intent SET payment_payload = ?, update_time = ? WHERE payment_id = ?",
                paymentPayload, Timestamp.from(now), paymentId.toString()) == 1;
    }

    private PaymentIntent find(String clause, Object parameter) {
        List<PaymentIntent> rows = jdbc.query("SELECT " + COLUMNS + " FROM payment_intent " + clause,
                PaymentIntentMapper::map, parameter);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private static PaymentIntent map(java.sql.ResultSet rs, int rowNumber) throws java.sql.SQLException {
        String journalId = rs.getString("account_journal_id");
        return new PaymentIntent(UUID.fromString(rs.getString("payment_id")), rs.getString("operation_id"),
                UUID.fromString(rs.getString("account_id")), rs.getBigDecimal("amount"),
                PaymentCreditCurrency.valueOf(rs.getString("currency")), rs.getString("channel_id"),
                rs.getString("merchant_order_no"), rs.getString("channel_order_no"),
                PaymentPlatformStatus.valueOf(rs.getString("platform_status")),
                PaymentChannelStatus.valueOf(rs.getString("channel_status")),
                PaymentAccountStatus.valueOf(rs.getString("account_status")),
                PaymentRefundStatus.valueOf(rs.getString("refund_status")),
                PaymentClearingStatus.valueOf(rs.getString("clearing_status")),
                journalId == null ? null : UUID.fromString(journalId), rs.getString("failure_code"),
                rs.getString("request_digest"), rs.getTimestamp("expires_at").toInstant(),
                rs.getTimestamp("create_time").toInstant(), rs.getTimestamp("update_time").toInstant(),
                rs.getString("payment_payload"));
    }

    public record ReconciliationSnapshotRead(Instant snapshotAt, List<PaymentIntent> payments) {
        public ReconciliationSnapshotRead {
            payments = List.copyOf(payments);
        }
    }
}
