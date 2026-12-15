package com.onecard.transaction.mapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class TransactionNotificationOutboxMapper {
    public record PendingEvent(String eventId, String eventJson, int attempts) {
    }

    private final JdbcTemplate jdbc;

    public TransactionNotificationOutboxMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long nextVersion(String aggregateId) {
        Long value = jdbc.queryForObject("SELECT COALESCE(MAX(aggregate_version), 0) + 1 "
                        + "FROM transaction_notification_outbox WHERE aggregate_id = ?", Long.class, aggregateId);
        return value == null ? 1 : value;
    }

    public void insert(String eventId, String aggregateId, long version, String eventJson, Instant now) {
        jdbc.update("INSERT INTO transaction_notification_outbox (event_id, aggregate_id, aggregate_version, event_json, "
                        + "delivery_status, attempts, next_attempt_at, create_time, update_time) VALUES (?, ?, ?, ?, 'PENDING', 0, ?, ?, ?)",
                eventId, aggregateId, version, eventJson, Timestamp.from(now), Timestamp.from(now), Timestamp.from(now));
    }

    public List<PendingEvent> pending(int limit, Instant now) {
        return jdbc.query("SELECT event_id, event_json, attempts FROM transaction_notification_outbox "
                        + "WHERE delivery_status = 'PENDING' AND next_attempt_at <= ? "
                        + "AND (lease_until IS NULL OR lease_until <= ?) ORDER BY update_time, event_id LIMIT ?",
                (rs, row) -> new PendingEvent(rs.getString("event_id"), rs.getString("event_json"), rs.getInt("attempts")),
                Timestamp.from(now), Timestamp.from(now), limit);
    }

    public boolean claim(String eventId, Instant now, Instant leaseUntil) {
        return jdbc.update("UPDATE transaction_notification_outbox SET attempts = attempts + 1, lease_until = ?, "
                        + "update_time = ? WHERE event_id = ? AND delivery_status = 'PENDING' "
                        + "AND (lease_until IS NULL OR lease_until <= ?)", Timestamp.from(leaseUntil), Timestamp.from(now),
                eventId, Timestamp.from(now)) == 1;
    }

    public boolean published(String eventId, Instant now) {
        return jdbc.update("UPDATE transaction_notification_outbox SET delivery_status = 'PUBLISHED', lease_until = NULL, "
                        + "update_time = ? WHERE event_id = ? AND delivery_status = 'PENDING'", Timestamp.from(now), eventId) == 1;
    }

    public boolean failed(String eventId, String status, int retrySeconds, String error, Instant now) {
        return jdbc.update("UPDATE transaction_notification_outbox SET delivery_status = ?, next_attempt_at = ?, "
                        + "lease_until = NULL, last_error = ?, update_time = ? WHERE event_id = ? AND delivery_status = 'PENDING'",
                status, Timestamp.from(now.plusSeconds(retrySeconds)), error, Timestamp.from(now), eventId) == 1;
    }
}
