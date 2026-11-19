package com.onecard.risk.mapper;

import com.onecard.risk.api.dto.AddBlacklistDTO;
import java.time.Instant;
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
}
