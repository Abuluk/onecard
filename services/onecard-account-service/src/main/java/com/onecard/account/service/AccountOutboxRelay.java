package com.onecard.account.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

public class AccountOutboxRelay {

    private static final Logger LOGGER = LoggerFactory.getLogger(AccountOutboxRelay.class);
    private static final long[] RETRY_SECONDS = {1, 2, 5, 10, 30};
    private static final int CLAIM_SECONDS = 60;
    private static final int CLAIM_BATCH_SIZE = 100;
    private static final int ACK_BATCH_SIZE = 100;
    private static final String CLAIM_SQL = "UPDATE account_outbox SET attempts = ?, "
            + "next_attempt_at = TIMESTAMPADD(SECOND, ?, CURRENT_TIMESTAMP(6)) "
            + "WHERE event_id = ? AND delivery_status = 'PENDING' AND attempts = ? "
            + "AND next_attempt_at <= CURRENT_TIMESTAMP(6)";
    private static final RowMapper<AccountOutboxEventWithAttempts> EVENT_MAPPER = AccountOutboxRelay::event;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final AccountEventPublisher publisher;
    private final int batchSize;
    private final int manualReviewAfter;

    public AccountOutboxRelay(
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager,
            AccountEventPublisher publisher,
            int batchSize,
            int manualReviewAfter) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
        this.publisher = publisher;
        this.batchSize = batchSize;
        this.manualReviewAfter = manualReviewAfter;
    }

    @Scheduled(fixedDelayString = "${onecard.outbox.poll-delay-ms:100}")
    public void publishPending() {
        List<AccountOutboxEventWithAttempts> events = jdbc.query(
                "SELECT event_id, operation_id, event_type, schema_version, aggregate_type, aggregate_id, "
                        + "payload, occurred_at, attempts FROM account_outbox "
                        + "WHERE delivery_status = 'PENDING' AND next_attempt_at <= CURRENT_TIMESTAMP(6) "
                        + "ORDER BY next_attempt_at, event_id LIMIT ?",
                EVENT_MAPPER, batchSize);
        List<AccountOutboxEventWithAttempts> published = new ArrayList<>(ACK_BATCH_SIZE);
        for (int offset = 0; offset < events.size(); offset += CLAIM_BATCH_SIZE) {
            List<AccountOutboxEventWithAttempts> candidates = events.subList(offset,
                    Math.min(offset + CLAIM_BATCH_SIZE, events.size()));
            for (AccountOutboxEventWithAttempts event : claim(candidates)) {
                PublishResult result = publish(event);
                if (result == PublishResult.PUBLISHED) published.add(event);
                if (!published.isEmpty() && (published.size() == ACK_BATCH_SIZE || result == PublishResult.FAILED)) {
                    acknowledge(published);
                    published.clear();
                }
            }
        }
        if (!published.isEmpty()) acknowledge(published);
    }

    private List<AccountOutboxEventWithAttempts> claim(List<AccountOutboxEventWithAttempts> candidates) {
        String matches = String.join(" OR ", Collections.nCopies(candidates.size(), "(event_id = ? AND attempts = ?)"));
        List<Object> parameters = new ArrayList<>(1 + candidates.size() * 2);
        parameters.add(CLAIM_SECONDS);
        for (AccountOutboxEventWithAttempts item : candidates) {
            parameters.add(item.event().eventId());
            parameters.add(item.attempts());
        }
        Integer count = transaction.execute(status -> {
            int result = jdbc.update("UPDATE account_outbox SET attempts = attempts + 1, "
                    + "next_attempt_at = TIMESTAMPADD(SECOND, ?, CURRENT_TIMESTAMP(6)) "
                    + "WHERE delivery_status = 'PENDING' AND next_attempt_at <= CURRENT_TIMESTAMP(6) "
                    + "AND (" + matches + ")", parameters.toArray());
            if (result < 0 || result > candidates.size()) throw new IllegalStateException("Invalid outbox claim count");
            if (result > 0 && result < candidates.size()) {
                // A partial count cannot identify which candidates this relay owns.
                status.setRollbackOnly();
                return null;
            }
            return result;
        });
        if (count != null) return count == 0 ? List.of() : candidates;
        List<AccountOutboxEventWithAttempts> claimed = new ArrayList<>(candidates.size());
        for (AccountOutboxEventWithAttempts item : candidates) {
            if (jdbc.update(CLAIM_SQL, item.attempts() + 1, CLAIM_SECONDS, item.event().eventId(), item.attempts()) == 1) {
                claimed.add(item);
            }
        }
        return claimed;
    }

    private PublishResult publish(AccountOutboxEventWithAttempts item) {
        // The attempt number fences stale senders after an expired claim is acquired again.
        int attempts = item.attempts() + 1;

        Exception failure = null;
        try {
            publisher.publish(item.event());
        } catch (Exception exception) {
            failure = exception;
        }
        if (failure == null) {
            return PublishResult.PUBLISHED;
        }

        boolean manualReview = attempts >= manualReviewAfter;
        int retryDelay = retryDelaySeconds(attempts);
        String status = manualReview ? "MANUAL_REVIEW" : "PENDING";
        String error = failure.getClass().getSimpleName();
        int updated = jdbc.update("UPDATE account_outbox SET delivery_status = ?, "
                        + "next_attempt_at = TIMESTAMPADD(SECOND, ?, CURRENT_TIMESTAMP(6)), "
                        + "last_error = ? WHERE event_id = ? AND delivery_status = 'PENDING' AND attempts = ?",
                status, retryDelay, error, item.event().eventId(), attempts);
        if (updated != 1) return PublishResult.FAILED;
        if (manualReview) {
            LOGGER.error("Account outbox event requires manual review eventId={} attempts={} errorType={}",
                    item.event().eventId(), attempts, error);
        } else {
            LOGGER.warn("Account outbox publish failed eventId={} attempts={} retryAfterSeconds={} errorType={}",
                    item.event().eventId(), attempts, retryDelay, error);
        }
        return PublishResult.FAILED;
    }

    private void acknowledge(List<AccountOutboxEventWithAttempts> published) {
        String matches = String.join(" OR ", Collections.nCopies(published.size(), "(event_id = ? AND attempts = ?)"));
        List<Object> parameters = new ArrayList<>(published.size() * 2);
        for (AccountOutboxEventWithAttempts item : published) {
            parameters.add(item.event().eventId());
            parameters.add(item.attempts() + 1);
        }
        jdbc.update("UPDATE account_outbox SET delivery_status = 'PUBLISHED', "
                + "published_at = CURRENT_TIMESTAMP(6), last_error = NULL "
                + "WHERE delivery_status = 'PENDING' AND (" + matches + ")", parameters.toArray());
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

    private enum PublishResult {
        PUBLISHED, FAILED
    }
}
