package com.onecard.notification.mapper;

import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.api.dto.NotificationEventType;
import com.onecard.notification.vo.NotificationPreferenceVO;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class NotificationPreferenceMapper {
    private final JdbcTemplate jdbc;

    public NotificationPreferenceMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public NotificationPreferenceVO find(String tenantId, String recipientRef, NotificationEventType eventType,
            NotificationChannel channel) {
        return jdbc.query("SELECT tenant_id, recipient_ref, event_type, channel, enabled, actor_ref "
                        + "FROM notification_preference WHERE tenant_id = ? AND recipient_ref = ? "
                        + "AND event_type = ? AND channel = ?", (rs, row) -> new NotificationPreferenceVO(
                        rs.getString("tenant_id"), rs.getString("recipient_ref"),
                        NotificationEventType.valueOf(rs.getString("event_type")),
                        NotificationChannel.valueOf(rs.getString("channel")), rs.getBoolean("enabled"),
                        rs.getString("actor_ref")), tenantId, recipientRef, eventType.name(), channel.name())
                .stream().findFirst().orElse(null);
    }

    public List<NotificationPreferenceVO> list(String tenantId, String recipientRef, NotificationEventType eventType) {
        return jdbc.query("SELECT tenant_id, recipient_ref, event_type, channel, enabled, actor_ref "
                        + "FROM notification_preference WHERE tenant_id = ? AND recipient_ref = ? AND event_type = ? "
                        + "ORDER BY channel", (rs, row) -> new NotificationPreferenceVO(rs.getString("tenant_id"),
                        rs.getString("recipient_ref"), NotificationEventType.valueOf(rs.getString("event_type")),
                        NotificationChannel.valueOf(rs.getString("channel")), rs.getBoolean("enabled"),
                        rs.getString("actor_ref")), tenantId, recipientRef, eventType.name());
    }

    public List<NotificationPreferenceVO> listForRecipient(String tenantId, String recipientRef) {
        return jdbc.query("SELECT tenant_id, recipient_ref, event_type, channel, enabled, actor_ref "
                        + "FROM notification_preference WHERE tenant_id = ? AND recipient_ref = ? "
                        + "ORDER BY event_type, channel", (rs, row) -> new NotificationPreferenceVO(
                        rs.getString("tenant_id"), rs.getString("recipient_ref"),
                        NotificationEventType.valueOf(rs.getString("event_type")),
                        NotificationChannel.valueOf(rs.getString("channel")), rs.getBoolean("enabled"),
                        rs.getString("actor_ref")), tenantId, recipientRef);
    }

    public void upsert(String tenantId, String recipientRef, NotificationEventType eventType,
            NotificationChannel channel, boolean enabled, String actorRef, Instant now) {
        int updated = jdbc.update("UPDATE notification_preference SET enabled = ?, actor_ref = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND recipient_ref = ? AND event_type = ? AND channel = ?", enabled,
                actorRef, Timestamp.from(now), tenantId, recipientRef, eventType.name(), channel.name());
        if (updated == 1) return;
        try {
            jdbc.update("INSERT INTO notification_preference (tenant_id, recipient_ref, event_type, channel, enabled, "
                            + "actor_ref, create_time, update_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?)", tenantId,
                    recipientRef, eventType.name(), channel.name(), enabled, actorRef, Timestamp.from(now),
                    Timestamp.from(now));
        } catch (DuplicateKeyException exception) {
            jdbc.update("UPDATE notification_preference SET enabled = ?, actor_ref = ?, update_time = ? "
                            + "WHERE tenant_id = ? AND recipient_ref = ? AND event_type = ? AND channel = ?", enabled,
                    actorRef, Timestamp.from(now), tenantId, recipientRef, eventType.name(), channel.name());
        }
    }
}
