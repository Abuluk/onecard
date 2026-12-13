package com.onecard.payment.mapper;

import com.onecard.payment.api.dto.PaymentCallbackEventType;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.entity.PaymentCallbackEvent;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PaymentCallbackMapper {
    private static final String COLUMNS = "callback_id, channel_id, event_id, event_type, channel_order_no, payment_id, "
            + "refund_id, amount, currency, outcome, payload_digest, callback_nonce, signature_status, processing_status, "
            + "received_time, update_time";
    private final JdbcTemplate jdbc;

    public PaymentCallbackMapper(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public void insert(PaymentCallbackEvent value) {
        jdbc.update("INSERT INTO payment_callback_event (callback_id, channel_id, event_id, event_type, channel_order_no, "
                        + "payment_id, refund_id, amount, currency, outcome, payload_digest, callback_nonce, signature_status, "
                        + "processing_status, received_time, update_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                value.callbackId().toString(), value.channelId(), value.eventId(), value.eventType().name(), value.channelOrderNo(),
                value.paymentId() == null ? null : value.paymentId().toString(),
                value.refundId() == null ? null : value.refundId().toString(), value.amount(), value.currency().name(), value.outcome(),
                value.payloadDigest(), value.callbackNonce(), value.signatureStatus(), value.processingStatus(),
                Timestamp.from(value.receivedAt()), Timestamp.from(value.updatedAt()));
    }

    public PaymentCallbackEvent find(String channelId, String eventId) {
        List<PaymentCallbackEvent> rows = jdbc.query("SELECT " + COLUMNS + " FROM payment_callback_event WHERE channel_id = ? AND event_id = ?",
                PaymentCallbackMapper::map, channelId, eventId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public PaymentCallbackEvent findByNonce(String channelId, String nonce) {
        List<PaymentCallbackEvent> rows = jdbc.query("SELECT " + COLUMNS + " FROM payment_callback_event WHERE channel_id = ? AND callback_nonce = ?",
                PaymentCallbackMapper::map, channelId, nonce);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public List<PaymentCallbackEvent> nextPending(int limit) {
        return jdbc.query("SELECT " + COLUMNS + " FROM payment_callback_event "
                        + "WHERE processing_status IN ('RECEIVED', 'ACCOUNT_UNKNOWN') "
                        + "ORDER BY received_time ASC, callback_id ASC LIMIT ?",
                PaymentCallbackMapper::map, limit);
    }

    public long countPending() {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM payment_callback_event "
                + "WHERE processing_status IN ('RECEIVED', 'ACCOUNT_UNKNOWN')", Long.class);
        return count == null ? 0 : count;
    }

    public boolean markProcessed(UUID callbackId, String status, Instant now) {
        return jdbc.update("UPDATE payment_callback_event SET processing_status = ?, update_time = ? WHERE callback_id = ?",
                status, Timestamp.from(now), callbackId.toString()) == 1;
    }

    private static PaymentCallbackEvent map(java.sql.ResultSet rs, int rowNumber) throws java.sql.SQLException {
        String paymentId = rs.getString("payment_id");
        String refundId = rs.getString("refund_id");
        return new PaymentCallbackEvent(UUID.fromString(rs.getString("callback_id")), rs.getString("channel_id"),
                rs.getString("event_id"), PaymentCallbackEventType.valueOf(rs.getString("event_type")),
                rs.getString("channel_order_no"), paymentId == null ? null : UUID.fromString(paymentId),
                refundId == null ? null : UUID.fromString(refundId), rs.getBigDecimal("amount"),
                PaymentCreditCurrency.valueOf(rs.getString("currency")), rs.getString("outcome"),
                rs.getString("payload_digest"), rs.getString("callback_nonce"), rs.getString("signature_status"),
                rs.getString("processing_status"), rs.getTimestamp("received_time").toInstant(),
                rs.getTimestamp("update_time").toInstant());
    }
}
