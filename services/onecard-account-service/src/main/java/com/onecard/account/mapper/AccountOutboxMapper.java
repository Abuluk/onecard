package com.onecard.account.mapper;

import com.onecard.account.entity.AccountOutboxEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

public class AccountOutboxMapper {
    private final JdbcTemplate jdbc;

    public AccountOutboxMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<PendingEvent> pending(int limit) {
        return jdbc.query("SELECT event_id, operation_id, event_type, schema_version, aggregate_type, aggregate_id, "
                        + "payload, occurred_at, attempts FROM account_outbox "
                        + "WHERE delivery_status = 'PENDING' AND next_attempt_at <= CURRENT_TIMESTAMP(6) "
                        + "ORDER BY next_attempt_at, event_id LIMIT ?",
                (rs, rowNum) -> new PendingEvent(new AccountOutboxEvent(rs.getString("event_id"),
                        rs.getString("operation_id"), rs.getString("event_type"), rs.getInt("schema_version"),
                        rs.getString("aggregate_type"), rs.getString("aggregate_id"), rs.getString("payload"),
                        rs.getTimestamp("occurred_at").toInstant()), rs.getInt("attempts")), limit);
    }

    public int claimBatch(List<PendingEvent> candidates, int claimSeconds) {
        String matches = String.join(" OR ", Collections.nCopies(candidates.size(), "(event_id = ? AND attempts = ?)"));
        List<Object> parameters = new ArrayList<>(1 + candidates.size() * 2);
        parameters.add(claimSeconds);
        for (PendingEvent item : candidates) {
            parameters.add(item.event().eventId());
            parameters.add(item.attempts());
        }
        return jdbc.update("UPDATE account_outbox SET attempts = attempts + 1, "
                + "next_attempt_at = TIMESTAMPADD(SECOND, ?, CURRENT_TIMESTAMP(6)) "
                + "WHERE delivery_status = 'PENDING' AND next_attempt_at <= CURRENT_TIMESTAMP(6) "
                + "AND (" + matches + ")", parameters.toArray());
    }

    public int claim(PendingEvent item, int claimSeconds) {
        return jdbc.update("UPDATE account_outbox SET attempts = ?, "
                        + "next_attempt_at = TIMESTAMPADD(SECOND, ?, CURRENT_TIMESTAMP(6)) "
                        + "WHERE event_id = ? AND delivery_status = 'PENDING' AND attempts = ? "
                        + "AND next_attempt_at <= CURRENT_TIMESTAMP(6)",
                item.attempts() + 1, claimSeconds, item.event().eventId(), item.attempts());
    }

    public int failed(PendingEvent item, String status, int retryDelay, String error) {
        return jdbc.update("UPDATE account_outbox SET delivery_status = ?, "
                        + "next_attempt_at = TIMESTAMPADD(SECOND, ?, CURRENT_TIMESTAMP(6)), "
                        + "last_error = ? WHERE event_id = ? AND delivery_status = 'PENDING' AND attempts = ?",
                status, retryDelay, error, item.event().eventId(), item.attempts() + 1);
    }

    public void acknowledge(List<PendingEvent> published) {
        String matches = String.join(" OR ", Collections.nCopies(published.size(), "(event_id = ? AND attempts = ?)"));
        List<Object> parameters = new ArrayList<>(published.size() * 2);
        for (PendingEvent item : published) {
            parameters.add(item.event().eventId());
            parameters.add(item.attempts() + 1);
        }
        jdbc.update("UPDATE account_outbox SET delivery_status = 'PUBLISHED', "
                + "published_at = CURRENT_TIMESTAMP(6), last_error = NULL "
                + "WHERE delivery_status = 'PENDING' AND (" + matches + ")", parameters.toArray());
    }

    public record PendingEvent(AccountOutboxEvent event, int attempts) {
    }
}
