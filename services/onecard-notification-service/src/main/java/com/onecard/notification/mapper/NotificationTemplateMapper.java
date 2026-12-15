package com.onecard.notification.mapper;

import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.entity.NotificationTemplateRecord;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class NotificationTemplateMapper {
    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    public NotificationTemplateMapper(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public void insert(String code, int version, NotificationChannel channel, String locale, String body,
            String variables, String actorRef, Instant now) {
        jdbc.update("INSERT INTO notification_template (template_id, template_code, template_version, channel, "
                        + "locale, template_status, body, variables_json, actor_ref, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, 'DRAFT', ?, ?, ?, ?, ?)", UUID.randomUUID().toString(), code, version,
                channel.name(), locale, body, variables, actorRef, Timestamp.from(now), Timestamp.from(now));
    }

    public NotificationTemplateRecord find(String code, int version, NotificationChannel channel, String locale) {
        return jdbc.query("SELECT template_id, template_code, template_version, channel, locale, template_status, "
                        + "body, variables_json, actor_ref, published_at, update_time FROM notification_template "
                        + "WHERE template_code = ? AND template_version = ? AND channel = ? AND locale = ?",
                mapper(), code, version, channel.name(), locale).stream().findFirst().orElse(null);
    }

    public NotificationTemplateRecord findPublished(String code, NotificationChannel channel, String locale) {
        return jdbc.query("SELECT template_id, template_code, template_version, channel, locale, template_status, "
                        + "body, variables_json, actor_ref, published_at, update_time FROM notification_template "
                        + "WHERE template_code = ? AND channel = ? AND locale = ? AND template_status = 'PUBLISHED' "
                        + "ORDER BY template_version DESC LIMIT 1", mapper(), code, channel.name(), locale)
                .stream().findFirst().orElse(null);
    }

    public List<NotificationTemplateRecord> list(String code, int limit) {
        return jdbc.query("SELECT template_id, template_code, template_version, channel, locale, template_status, "
                        + "body, variables_json, actor_ref, published_at, update_time FROM notification_template "
                        + "WHERE template_code = ? ORDER BY template_version DESC, channel ASC, locale ASC LIMIT ?",
                mapper(), code, limit);
    }

    public boolean updateStatus(String code, int version, NotificationChannel channel, String locale, String status,
            String actorRef, Instant publishedAt, Instant now) {
        return jdbc.update("UPDATE notification_template SET template_status = ?, actor_ref = ?, published_at = ?, "
                        + "update_time = ? WHERE template_code = ? AND template_version = ? AND channel = ? AND locale = ?",
                status, actorRef, publishedAt == null ? null : Timestamp.from(publishedAt), Timestamp.from(now), code,
                version, channel.name(), locale) == 1;
    }

    private org.springframework.jdbc.core.RowMapper<NotificationTemplateRecord> mapper() {
        return (rs, rowNum) -> new NotificationTemplateRecord(rs.getString("template_id"),
                rs.getString("template_code"), rs.getInt("template_version"),
                NotificationChannel.valueOf(rs.getString("channel")), rs.getString("locale"),
                rs.getString("template_status"), rs.getString("body"), parseVariables(rs.getString("variables_json")),
                rs.getString("actor_ref"), rs.getTimestamp("published_at") == null ? null
                        : rs.getTimestamp("published_at").toInstant(),
                rs.getTimestamp("update_time").toInstant());
    }

    private java.util.Set<String> parseVariables(String value) {
        try {
            return java.util.Set.of(json.readValue(value, String[].class));
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Notification template variables are invalid", exception);
        }
    }
}
