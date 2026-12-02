package com.onecard.access;

import com.onecard.access.mapper.DeviceEventInboxMapper;
import com.onecard.device.api.dto.DeviceEventDTO;
import com.onecard.device.api.dto.DeviceEventType;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import tools.jackson.databind.json.JsonMapper;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DeviceEventInboxMigrationTest {

    @Test
    void migrationUsesTextTypeSupportedByOceanBaseMySqlMode() throws Exception {
        try (InputStream migration = getClass().getResourceAsStream("/db/migration/V1__device_event_inbox.sql")) {
            assertThat(migration).isNotNull();
            assertThat(new String(migration.readAllBytes(), StandardCharsets.UTF_8))
                    .doesNotContain("LONGVARCHAR");
        }
    }

    @Test
    void migratesAccessInboxAndDeduplicatesByMessageIdentityAndDigest() throws Exception {
        SingleConnectionDataSource dataSource = new SingleConnectionDataSource(
                "jdbc:h2:mem:access_device_inbox;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
        try {
            Flyway flyway = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load();
            assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
            assertThat(flyway.migrate().migrationsExecuted).isZero();

            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            DeviceEventInboxMapper mapper = new DeviceEventInboxMapper(jdbc);
            DeviceEventDTO first = event("33333333-3333-3333-3333-333333333333", 19);
            Instant now = Instant.parse("2026-11-30T00:00:00Z");

            assertThat(mapper.accept(first, "a".repeat(64), "{\"zone\":\"north\"}", now))
                    .isEqualTo(DeviceEventInboxMapper.Acceptance.ACCEPTED);
            assertThat(mapper.accept(first, "a".repeat(64), "{\"zone\":\"north\"}", now))
                    .isEqualTo(DeviceEventInboxMapper.Acceptance.DUPLICATE);
            assertThat(mapper.accept(first, "b".repeat(64), "{\"zone\":\"south\"}", now))
                    .isEqualTo(DeviceEventInboxMapper.Acceptance.CONFLICT);
            assertThat(mapper.accept(event("44444444-4444-4444-4444-444444444444", 19),
                    "c".repeat(64), "{\"zone\":\"east\"}", now))
                    .isEqualTo(DeviceEventInboxMapper.Acceptance.CONFLICT);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_event_inbox", Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT payload_json FROM device_event_inbox", String.class))
                    .isEqualTo("{\"zone\":\"north\"}");
        } finally {
            dataSource.destroy();
        }
    }

    private static DeviceEventDTO event(String messageId, long sequence) throws Exception {
        return new DeviceEventDTO("school-a", "door-a", UUID.fromString(messageId), 1, sequence, "a".repeat(64),
                Instant.parse("2026-11-30T00:00:00Z"), Instant.parse("2026-11-30T00:00:00Z"),
                DeviceEventType.ACCESS, JsonMapper.builder().build().readTree("{\"zone\":\"north\"}"));
    }
}
