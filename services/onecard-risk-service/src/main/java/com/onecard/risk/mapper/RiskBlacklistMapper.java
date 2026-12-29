package com.onecard.risk.mapper;

import com.onecard.risk.api.dto.AddBlacklistDTO;
import com.onecard.risk.api.dto.BlacklistEntryVO;
import com.onecard.risk.api.dto.BlacklistSubjectType;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class RiskBlacklistMapper {
    private final JdbcTemplate jdbc;

    public RiskBlacklistMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID entryId, AddBlacklistDTO request, String actor) {
        jdbc.update("INSERT INTO risk_blacklist (entry_id, subject_type, subject_id, active_from, active_until, actor_id, reason) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)", entryId.toString(), request.subjectType().name(), request.subjectId().toString(),
                request.activeFrom(), request.activeUntil(), actor, request.reason());
    }

    public int revoke(UUID entryId) {
        return jdbc.update("UPDATE risk_blacklist SET revoked_at = CURRENT_TIMESTAMP(6), update_time = CURRENT_TIMESTAMP(6) "
                + "WHERE entry_id = ? AND revoked_at IS NULL", entryId.toString());
    }

    public boolean contains(String type, UUID subject, Instant at) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM risk_blacklist WHERE subject_type = ? AND subject_id = ? "
                + "AND revoked_at IS NULL AND active_from <= ? AND (active_until IS NULL OR active_until > ?)", Integer.class,
                type, subject.toString(), at, at);
        return count != null && count > 0;
    }

    public List<BlacklistEntryVO> list(UUID subjectId, int size, int offset) {
        String subject = subjectId == null ? null : subjectId.toString();
        return jdbc.query("SELECT entry_id, subject_type, subject_id, active_from, active_until, revoked_at, actor_id, reason "
                        + "FROM risk_blacklist WHERE (? IS NULL OR subject_id = ?) "
                        + "ORDER BY create_time DESC, entry_id DESC LIMIT ? OFFSET ?",
                (rs, n) -> new BlacklistEntryVO(UUID.fromString(rs.getString(1)), BlacklistSubjectType.valueOf(rs.getString(2)),
                        UUID.fromString(rs.getString(3)), rs.getTimestamp(4).toInstant(),
                        instant(rs.getTimestamp(5)), instant(rs.getTimestamp(6)), rs.getString(7), rs.getString(8)),
                subject, subject, size, offset);
    }

    public long count(UUID subjectId) {
        String subject = subjectId == null ? null : subjectId.toString();
        return jdbc.queryForObject("SELECT COUNT(*) FROM risk_blacklist WHERE (? IS NULL OR subject_id = ?)",
                Long.class, subject, subject);
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
