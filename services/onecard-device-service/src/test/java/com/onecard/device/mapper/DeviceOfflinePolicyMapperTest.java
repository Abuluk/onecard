package com.onecard.device.mapper;

import com.onecard.device.entity.DeviceOfflinePolicyRecord;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DeviceOfflinePolicyMapperTest {

    @Test
    void storesOneVersionedPolicyPerDeviceAndCard() {
        String database = "device_offline_policy_" + UUID.randomUUID().toString().replace("-", "");
        var source = new SingleConnectionDataSource("jdbc:h2:mem:" + database + ";MODE=MySQL", "sa", "", true);
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(source);
        Instant now = Instant.parse("2026-12-08T00:00:00Z");
        jdbc.update("INSERT INTO device_registry (tenant_id, terminal_id, device_type, protocol, "
                        + "certificate_fingerprint, certificate_serial_number, certificate_not_after, status, "
                        + "create_time, update_time) VALUES (?, ?, 'CONSUMPTION', 'HTTP_JSON', ?, '01A4F0', ?, "
                        + "'ACTIVE', ?, ?)",
                "school-a", "terminal-a", "a".repeat(64), Timestamp.from(now.plusSeconds(3600)),
                Timestamp.from(now), Timestamp.from(now));
        DeviceOfflinePolicyMapper mapper = new DeviceOfflinePolicyMapper(jdbc);
        UUID accountId = UUID.randomUUID();
        UUID cardId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();
        var policy = new DeviceOfflinePolicyRecord("school-a", "terminal-a", accountId, cardId, reservationId,
                1, new BigDecimal("5.00"), "[]");

        mapper.insert(policy, now);

        assertThat(mapper.find("school-a", "terminal-a", cardId, false)).isEqualTo(policy);
        var updated = new DeviceOfflinePolicyRecord("school-a", "terminal-a", accountId, cardId, reservationId,
                2, new BigDecimal("4.00"), "[{\"cardId\":\"" + cardId + "\",\"reason\":\"LOSS_REPORT\",\"mode\":3}]");
        mapper.update(updated, now.plusSeconds(1));
        assertThat(mapper.find("school-a", "terminal-a", cardId, true)).isEqualTo(updated);
        source.destroy();
    }
}
