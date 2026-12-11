package com.onecard.payment.mapper;

import java.sql.Timestamp;
import java.time.Instant;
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
}
