package com.onecard.device.service;

import com.onecard.device.api.dto.DeviceCommandStatus;
import com.onecard.device.api.dto.DeviceStateSignalType;
import com.onecard.device.entity.DeviceCommandRecord;
import com.onecard.device.entity.DeviceConnectionRecord;
import com.onecard.device.mapper.DeviceOutboxMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DeviceSignalOutboxWriterTest {

    @Test
    void persistsCommandAndStateNotificationsWithoutTheirSensitivePayloads() {
        String database = "device_signal_outbox_" + UUID.randomUUID().toString().replace("-", "");
        SingleConnectionDataSource dataSource = new SingleConnectionDataSource(
                "jdbc:h2:mem:" + database + ";MODE=MySQL", "sa", "", true);
        try {
            Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            Instant now = Instant.parse("2026-12-03T08:00:00Z");
            insertRegistry(jdbc, now);
            DeviceSignalOutboxWriter writer = new DeviceSignalOutboxWriter(new DeviceOutboxMapper(jdbc),
                    JsonMapper.builder().build());
            UUID commandId = UUID.randomUUID();
            DeviceCommandRecord command = new DeviceCommandRecord("school-a", "terminal-a", commandId,
                    "command-idempotency-key", "SYNC_CLOCK", 4, 12L, now.plusSeconds(600), "a".repeat(64),
                    "{\"sensitiveCommandValue\":\"not-published\"}", DeviceCommandStatus.PENDING,
                    "provisioner", "b".repeat(64), null, null, null, null, 0, now, null, now, now);

            writer.commandCreated(command, now);
            writer.stateChanged("school-a", "terminal-a", DeviceStateSignalType.DESIRED_SHADOW_UPDATED,
                    13, "c".repeat(64), now);
            writer.connectionsOffline(List.of(new DeviceConnectionRecord("school-a", "terminal-a",
                    UUID.randomUUID(), 13, "HTTP_JSON_V1", "sim-1.0", now.minusSeconds(120))), now);

            assertThat(jdbc.queryForList("SELECT event_type FROM device_outbox ORDER BY event_type", String.class))
                    .containsExactly("DEVICE_COMMAND", "DEVICE_STATE", "DEVICE_STATE");
            String commandJson = jdbc.queryForObject("SELECT payload_json FROM device_outbox "
                    + "WHERE event_type = 'DEVICE_COMMAND'", String.class);
            assertThat(commandJson).contains(commandId.toString(), "commandVersion", "payloadDigest")
                    .doesNotContain("sensitiveCommandValue", "not-published");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_outbox WHERE event_type = 'DEVICE_STATE'",
                    Integer.class)).isEqualTo(2);
        } finally {
            dataSource.destroy();
        }
    }

    private static void insertRegistry(JdbcTemplate jdbc, Instant now) {
        Timestamp timestamp = Timestamp.from(now);
        jdbc.update("INSERT INTO device_registry (tenant_id, terminal_id, device_type, protocol, "
                        + "certificate_fingerprint, certificate_serial_number, certificate_not_after, status, "
                        + "create_time, update_time) VALUES ('school-a', 'terminal-a', 'CONSUMPTION', 'HTTP_JSON', "
                        + "?, 'signal-test', ?, 'ACTIVE', ?, ?)", "d".repeat(64),
                Timestamp.from(now.plusSeconds(86400)), timestamp, timestamp);
    }
}
