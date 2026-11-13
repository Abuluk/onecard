package com.onecard.account;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.scheduling.annotation.Scheduled;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

public class AccountOutboxRelay {

    private static final Logger LOGGER = LoggerFactory.getLogger(AccountOutboxRelay.class);
    private static final long[] RETRY_SECONDS = {1, 2, 5, 10, 30};
    private static final RowMapper<AccountOutboxEventWithAttempts> EVENT_MAPPER = AccountOutboxRelay::event;

    private final JdbcTemplate jdbc;
    private final AccountEventPublisher publisher;
    private final Clock clock;
    private final int batchSize;
    private final int manualReviewAfter;

    public AccountOutboxRelay(
            JdbcTemplate jdbc,
            AccountEventPublisher publisher,
            Clock clock,
            int batchSize,
            int manualReviewAfter) {
        this.jdbc = jdbc;
        this.publisher = publisher;
        this.clock = clock;
        this.batchSize = batchSize;
        this.manualReviewAfter = manualReviewAfter;
    }

    @Scheduled(fixedDelayString = "${onecard.outbox.poll-delay-ms:1000}")
    public void publishPending() {
        List<AccountOutboxEventWithAttempts> events = jdbc.query(
                "SELECT event_id, operation_id, event_type, schema_version, aggregate_type, aggregate_id, "
                        + "payload, occurred_at, attempts FROM account_outbox "
                        + "WHERE delivery_status = 'PENDING' AND next_attempt_at <= ? "
                        + "ORDER BY occurred_at LIMIT ?",
                EVENT_MAPPER, Timestamp.from(clock.instant()), batchSize);
        events.forEach(this::publish);
    }

    private void publish(AccountOutboxEventWithAttempts item) {
        int attempts = item.attempts() + 1;
        Exception failure = null;
        try {
            publisher.publish(item.event());
        } catch (Exception exception) {
            failure = exception;
        }
        if (failure == null) {
            jdbc.update("UPDATE account_outbox SET delivery_status = 'PUBLISHED', attempts = ?, "
                            + "published_at = ?, last_error = NULL WHERE event_id = ? AND delivery_status = 'PENDING'",
                    attempts, Timestamp.from(clock.instant()), item.event().eventId());
            return;
        }

        boolean manualReview = attempts >= manualReviewAfter;
        int retryDelay = retryDelaySeconds(attempts);
        Instant nextAttempt = clock.instant().plusSeconds(retryDelay);
        String status = manualReview ? "MANUAL_REVIEW" : "PENDING";
        String error = failure.getClass().getSimpleName();
        jdbc.update("UPDATE account_outbox SET delivery_status = ?, attempts = ?, next_attempt_at = ?, "
                        + "last_error = ? WHERE event_id = ? AND delivery_status = 'PENDING'",
                status, attempts, Timestamp.from(nextAttempt), error, item.event().eventId());
        if (manualReview) {
            LOGGER.error("Account outbox event requires manual review eventId={} attempts={} errorType={}",
                    item.event().eventId(), attempts, error);
        } else {
            LOGGER.warn("Account outbox publish failed eventId={} attempts={} retryAfterSeconds={} errorType={}",
                    item.event().eventId(), attempts, retryDelay, error);
        }
    }

    private static int retryDelaySeconds(int attempts) {
        if (attempts <= RETRY_SECONDS.length) return Math.toIntExact(RETRY_SECONDS[attempts - 1]);
        return ThreadLocalRandom.current().nextInt(30, 61);
    }

    private static AccountOutboxEventWithAttempts event(ResultSet rs, int rowNum) throws SQLException {
        return new AccountOutboxEventWithAttempts(new AccountOutboxEvent(
                rs.getString("event_id"),
                rs.getString("operation_id"),
                rs.getString("event_type"),
                rs.getInt("schema_version"),
                rs.getString("aggregate_type"),
                rs.getString("aggregate_id"),
                rs.getString("payload"),
                rs.getTimestamp("occurred_at").toInstant()), rs.getInt("attempts"));
    }

    private record AccountOutboxEventWithAttempts(AccountOutboxEvent event, int attempts) {
    }
}
