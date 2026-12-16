package com.onecard.payment.mapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PaymentChannelAttemptMapper {
    private final JdbcTemplate jdbc;

    public PaymentChannelAttemptMapper(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public UUID begin(UUID paymentId, String requestType, String requestNo, Instant now) {
        UUID attemptId = UUID.randomUUID();
        jdbc.update("INSERT INTO payment_channel_attempt (attempt_id, payment_id, request_type, request_no, "
                        + "request_time, status) VALUES (?, ?, ?, ?, ?, 'SUBMITTING')",
                attemptId.toString(), paymentId.toString(), requestType, requestNo, Timestamp.from(now));
        return attemptId;
    }

    public boolean complete(UUID attemptId, String status, String providerCode, String responseDigest,
            String retryReason, Instant now) {
        return jdbc.update("UPDATE payment_channel_attempt SET response_time = ?, status = ?, provider_code = ?, "
                        + "response_digest = ?, retry_reason = ? WHERE attempt_id = ? AND status = 'SUBMITTING'",
                Timestamp.from(now), status, providerCode, responseDigest, retryReason, attemptId.toString()) == 1;
    }

    public Map<UUID, Instant> firstSuccessfulResponses(List<UUID> paymentIds, Instant snapshotAt) {
        if (paymentIds.isEmpty()) return Map.of();
        String placeholders = String.join(",", java.util.Collections.nCopies(paymentIds.size(), "?"));
        List<PaymentResponseTime> rows = jdbc.query("SELECT payment_id, MIN(response_time) AS response_time "
                        + "FROM payment_channel_attempt WHERE payment_id IN (" + placeholders + ") "
                        + "AND request_type IN ('PAYMENT_CREATE', 'PAYMENT_QUERY') AND status = 'SUCCEEDED' "
                        + "AND response_time <= ? "
                        + "GROUP BY payment_id", (rs, row) -> new PaymentResponseTime(
                                UUID.fromString(rs.getString("payment_id")),
                                rs.getTimestamp("response_time").toInstant()),
                appendSnapshotAt(paymentIds, snapshotAt));
        Map<UUID, Instant> result = new LinkedHashMap<>();
        rows.forEach(value -> result.put(value.paymentId(), value.responseTime()));
        return Map.copyOf(result);
    }

    private record PaymentResponseTime(UUID paymentId, Instant responseTime) {
    }

    private static Object[] appendSnapshotAt(List<UUID> paymentIds, Instant snapshotAt) {
        Object[] parameters = new Object[paymentIds.size() + 1];
        for (int index = 0; index < paymentIds.size(); index++) {
            parameters[index] = paymentIds.get(index).toString();
        }
        parameters[paymentIds.size()] = Timestamp.from(snapshotAt);
        return parameters;
    }
}
