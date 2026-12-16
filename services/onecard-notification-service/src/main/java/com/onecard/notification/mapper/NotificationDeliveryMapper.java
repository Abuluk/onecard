package com.onecard.notification.mapper;

import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.api.dto.NotificationDeliveryStatus;
import com.onecard.notification.api.dto.NotificationEventType;
import com.onecard.notification.entity.NotificationDeliveryWork;
import com.onecard.notification.vo.NotificationDeadLetterVO;
import com.onecard.notification.vo.NotificationResultVO;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class NotificationDeliveryMapper {
    public record BacklogStatus(String status, long count, Instant oldestCreateTime) {
    }

    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    public NotificationDeliveryMapper(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public NotificationResultVO findResult(UUID notificationId) {
        return jdbc.query("SELECT d.notification_id, d.event_id, e.aggregate_id, d.event_type, d.delivery_status, "
                        + "d.channel, d.provider_outcome, d.last_failure_code, d.update_time "
                        + "FROM notification_delivery d JOIN notification_event_inbox e ON e.event_id = d.event_id "
                        + "WHERE d.notification_id = ?", (rs, row) -> new NotificationResultVO(
                        UUID.fromString(rs.getString("notification_id")), rs.getString("event_id"),
                        rs.getString("aggregate_id"), NotificationEventType.valueOf(rs.getString("event_type")),
                        NotificationDeliveryStatus.valueOf(rs.getString("delivery_status")),
                        NotificationChannel.valueOf(rs.getString("channel")), rs.getString("provider_outcome"),
                        rs.getString("last_failure_code"), rs.getTimestamp("update_time").toInstant()),
                notificationId.toString()).stream().findFirst().orElse(null);
    }

    public List<NotificationResultVO> findByEvent(String eventId, int limit) {
        return jdbc.query("SELECT d.notification_id, d.event_id, e.aggregate_id, d.event_type, d.delivery_status, "
                        + "d.channel, d.provider_outcome, d.last_failure_code, d.update_time "
                        + "FROM notification_delivery d JOIN notification_event_inbox e ON e.event_id = d.event_id "
                        + "WHERE d.event_id = ? ORDER BY d.update_time DESC, d.notification_id ASC LIMIT ?",
                (rs, row) -> new NotificationResultVO(UUID.fromString(rs.getString("notification_id")),
                        rs.getString("event_id"), rs.getString("aggregate_id"),
                        NotificationEventType.valueOf(rs.getString("event_type")),
                        NotificationDeliveryStatus.valueOf(rs.getString("delivery_status")),
                        NotificationChannel.valueOf(rs.getString("channel")), rs.getString("provider_outcome"),
                        rs.getString("last_failure_code"), rs.getTimestamp("update_time").toInstant()), eventId, limit);
    }

    public NotificationDeliveryWork claimNext(Instant now, Instant leaseUntil) {
        List<String> candidates = jdbc.query("SELECT notification_id FROM notification_delivery "
                        + "WHERE delivery_status IN ('PENDING', 'RETRY_WAITING', 'RATE_LIMITED', 'SENDING') "
                        + "AND (next_attempt_at IS NULL OR next_attempt_at <= ?) "
                        + "AND (lease_until IS NULL OR lease_until <= ?) ORDER BY update_time ASC, notification_id ASC LIMIT 1",
                (rs, row) -> rs.getString("notification_id"), Timestamp.from(now), Timestamp.from(now));
        if (candidates.isEmpty()) return null;
        String id = candidates.getFirst();
        int claimed = jdbc.update("UPDATE notification_delivery SET delivery_status = 'SENDING', attempt_count = "
                        + "attempt_count + 1, lease_until = ?, last_attempt_at = ?, update_time = ? "
                        + "WHERE notification_id = ? AND delivery_status IN ('PENDING', 'RETRY_WAITING', 'RATE_LIMITED', 'SENDING') "
                        + "AND (lease_until IS NULL OR lease_until <= ?)", Timestamp.from(leaseUntil), Timestamp.from(now),
                Timestamp.from(now), id, Timestamp.from(now));
        if (claimed != 1) return null;
        return findWork(UUID.fromString(id));
    }

    public NotificationDeliveryWork findWork(UUID notificationId) {
        return jdbc.query("SELECT d.notification_id, d.event_id, d.tenant_id, d.recipient_ref, d.event_type, d.channel, "
                        + "d.template_code, d.template_version, d.attempt_count, d.lease_until, e.aggregate_version, "
                        + "e.aggregate_type, e.aggregate_id, e.payload_json FROM notification_delivery d "
                        + "JOIN notification_event_inbox e ON e.event_id = d.event_id WHERE d.notification_id = ?",
                (rs, row) -> new NotificationDeliveryWork(UUID.fromString(rs.getString("notification_id")),
                        rs.getString("event_id"), rs.getString("tenant_id"), rs.getString("recipient_ref"),
                        NotificationEventType.valueOf(rs.getString("event_type")),
                        NotificationChannel.valueOf(rs.getString("channel")), rs.getString("template_code"),
                        rs.getInt("template_version"), rs.getLong("aggregate_version"),
                        rs.getString("aggregate_type"), rs.getString("aggregate_id"),
                        json.readTree(rs.getString("payload_json")), rs.getInt("attempt_count"),
                        rs.getTimestamp("lease_until").toInstant()), notificationId.toString()).stream().findFirst()
                .orElse(null);
    }

    public long currentAggregateVersion(String tenantId, String aggregateType, String aggregateId) {
        return jdbc.queryForObject("SELECT latest_version FROM notification_aggregate_checkpoint "
                        + "WHERE tenant_id = ? AND aggregate_type = ? AND aggregate_id = ?", Long.class, tenantId,
                aggregateType, aggregateId);
    }

    public List<BacklogStatus> backlogStatusCounts() {
        return jdbc.query("SELECT delivery_status, COUNT(*) AS delivery_count, MIN(create_time) AS oldest_create_time "
                        + "FROM notification_delivery WHERE delivery_status IN ('PENDING', 'RETRY_WAITING', "
                        + "'RATE_LIMITED', 'SENDING') GROUP BY delivery_status",
                (rs, row) -> new BacklogStatus(rs.getString("delivery_status"), rs.getLong("delivery_count"),
                        rs.getTimestamp("oldest_create_time").toInstant()));
    }

    public long countOpenDeadLetters() {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM notification_dead_letter WHERE review_status = 'OPEN'",
                Long.class);
        return count == null ? 0 : count;
    }

    public void recordAttempt(NotificationDeliveryWork work, String providerProfile, String requestDigest,
            String outcome, String failureCode, String responseDigest, Instant startedAt, Instant completedAt) {
        jdbc.update("INSERT INTO notification_provider_attempt (attempt_id, notification_id, attempt_no, "
                        + "provider_profile, request_digest, provider_outcome, failure_code, response_digest, "
                        + "started_at, completed_at, create_time, update_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID().toString(), work.notificationId().toString(), work.attemptCount(), providerProfile,
                requestDigest, outcome, failureCode, responseDigest, Timestamp.from(startedAt), Timestamp.from(completedAt),
                Timestamp.from(startedAt), Timestamp.from(completedAt));
    }

    public boolean finish(NotificationDeliveryWork work, NotificationDeliveryStatus status, String providerOutcome,
            String failureCode, Instant nextAttemptAt, Instant now) {
        return jdbc.update("UPDATE notification_delivery SET delivery_status = ?, provider_outcome = ?, "
                        + "last_failure_code = ?, next_attempt_at = ?, lease_until = NULL, update_time = ? "
                        + "WHERE notification_id = ? AND delivery_status = 'SENDING'", status.name(), providerOutcome,
                failureCode, nextAttemptAt == null ? null : Timestamp.from(nextAttemptAt), Timestamp.from(now),
                work.notificationId().toString()) == 1;
    }

    public void insertDeadLetter(NotificationDeliveryWork work, String reasonCode, String detail, Instant now) {
        try {
            jdbc.update("INSERT INTO notification_dead_letter (dead_letter_id, notification_id, event_id, reason_code, "
                            + "reason_detail, review_status, create_time, update_time) VALUES (?, ?, ?, ?, ?, 'OPEN', ?, ?)",
                    UUID.randomUUID().toString(), work.notificationId().toString(), work.eventId(), reasonCode, detail,
                    Timestamp.from(now), Timestamp.from(now));
        } catch (DuplicateKeyException ignored) {
            jdbc.update("UPDATE notification_dead_letter SET reason_detail = ?, update_time = ? "
                            + "WHERE notification_id = ?", detail, Timestamp.from(now), work.notificationId().toString());
        }
    }

    public boolean replay(UUID notificationId, Instant now) {
        int updated = jdbc.update("UPDATE notification_delivery SET delivery_status = 'PENDING', next_attempt_at = ?, "
                        + "lease_until = NULL, last_failure_code = NULL, update_time = ? WHERE notification_id = ? "
                        + "AND delivery_status IN ('FAILED', 'MANUAL_REVIEW', 'EXPIRED')", Timestamp.from(now),
                Timestamp.from(now), notificationId.toString());
        if (updated != 1) return false;
        jdbc.update("UPDATE notification_dead_letter SET review_status = 'REPLAYED', reviewed_at = ?, update_time = ? "
                        + "WHERE notification_id = ? AND review_status = 'OPEN'", Timestamp.from(now),
                Timestamp.from(now), notificationId.toString());
        return true;
    }

    public boolean insertReplay(String idempotencyKey, UUID notificationId, String actorRef, String requestDigest,
            Instant now) {
        try {
            jdbc.update("INSERT INTO notification_replay_operation (replay_id, idempotency_key, notification_id, "
                            + "actor_ref, request_digest, replay_status, create_time, update_time) VALUES (?, ?, ?, ?, ?, "
                            + "'REQUESTED', ?, ?)", UUID.randomUUID().toString(), idempotencyKey, notificationId.toString(),
                    actorRef, requestDigest, Timestamp.from(now), Timestamp.from(now));
            return true;
        } catch (DuplicateKeyException exception) {
            return false;
        }
    }

    public String replayRequestDigest(String idempotencyKey) {
        return jdbc.query("SELECT request_digest FROM notification_replay_operation WHERE idempotency_key = ?",
                (rs, row) -> rs.getString("request_digest"), idempotencyKey).stream().findFirst().orElse(null);
    }

    public void completeReplay(String idempotencyKey, String status, String resultCode, Instant now) {
        jdbc.update("UPDATE notification_replay_operation SET replay_status = ?, result_code = ?, update_time = ? "
                        + "WHERE idempotency_key = ?", status, resultCode, Timestamp.from(now), idempotencyKey);
    }

    public List<NotificationDeadLetterVO> listDeadLetters(int limit) {
        return jdbc.query("SELECT notification_id, event_id, reason_code, review_status, reviewed_by, reviewed_at, "
                        + "update_time FROM notification_dead_letter ORDER BY update_time DESC, dead_letter_id ASC LIMIT ?",
                (rs, row) -> new NotificationDeadLetterVO(UUID.fromString(rs.getString("notification_id")),
                        rs.getString("event_id"), rs.getString("reason_code"), rs.getString("review_status"),
                        rs.getString("reviewed_by"), rs.getTimestamp("reviewed_at") == null ? null
                                : rs.getTimestamp("reviewed_at").toInstant(),
                        rs.getTimestamp("update_time").toInstant()), limit);
    }
}
