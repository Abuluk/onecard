package com.onecard.access.mapper;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;

@Repository
public class AccessOverviewMapper {
    private final JdbcTemplate jdbc;

    public AccessOverviewMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long countDoors(String tenantId, String status) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM access_door_asset WHERE tenant_id = ? AND asset_status = ?",
                Long.class, tenantId, status);
        return count == null ? 0 : count;
    }

    public long countEvents(String tenantId, String outcome, Instant from, Instant to) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM access_security_audit_event "
                        + "WHERE tenant_id = ? AND outcome = ? AND occurred_at >= ? AND occurred_at < ?",
                Long.class, tenantId, outcome, Timestamp.from(from), Timestamp.from(to));
        return count == null ? 0 : count;
    }
}
