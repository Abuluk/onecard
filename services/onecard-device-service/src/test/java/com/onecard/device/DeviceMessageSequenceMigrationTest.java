package com.onecard.device;

import com.onecard.device.mapper.DeviceMessageSequenceMapper;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DeviceMessageSequenceMigrationTest {

    private static final String TENANT_ID = "school-a";
    private static final String TERMINAL_ID = "terminal-a";
    private static final Instant NOW = Instant.parse("2026-11-30T00:00:00Z");

    @Test
    void backfillsLegacySequencesAndMessageIdsWithoutFailingOnCrossTypeCollisions() {
        String database = "device_message_sequence_" + UUID.randomUUID().toString().replace("-", "");
        SingleConnectionDataSource dataSource = new SingleConnectionDataSource(
                "jdbc:h2:mem:" + database + ";MODE=MySQL", "sa", "", true);
        try {
            Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                    .target(MigrationVersion.fromVersion("7")).load().migrate();
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            insertRegistry(jdbc);
            insertLegacyCursor(jdbc);
            insertEvent(jdbc, "11111111-1111-1111-1111-111111111111", 10);
            insertHeartbeat(jdbc, "22222222-2222-2222-2222-222222222222", 10);
            insertShadowReport(jdbc, "33333333-3333-3333-3333-333333333333", 11);
            insertEvent(jdbc, "33333333-3333-3333-3333-333333333333", 12);

            Flyway current = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load();
            current.migrate();
            assertThat(current.info().current().getVersion().getVersion()).isEqualTo("18");
            assertThat(current.migrate().migrationsExecuted).isZero();

            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_message_sequence", Integer.class)).isEqualTo(3);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_message_identity", Integer.class)).isEqualTo(3);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_inbox", Integer.class)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_heartbeat", Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_shadow_report", Integer.class)).isEqualTo(1);

            DeviceMessageSequenceMapper sequenceMapper = new DeviceMessageSequenceMapper(jdbc);
            assertThat(sequenceMapper.lockNextExpected(TENANT_ID, TERMINAL_ID, NOW)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT cursor_version FROM device_event_sequence "
                    + "WHERE tenant_id = ? AND terminal_id = ?", Integer.class, TENANT_ID, TERMINAL_ID)).isEqualTo(1);
            sequenceMapper.reserve(TENANT_ID, TERMINAL_ID, 1, "44444444-4444-4444-4444-444444444444", NOW);
            assertThat(sequenceMapper.advanceNextExpected(TENANT_ID, TERMINAL_ID, 1, NOW)).isEqualTo(2);
        } finally {
            dataSource.destroy();
        }
    }

    private static void insertRegistry(JdbcTemplate jdbc) {
        Timestamp timestamp = Timestamp.from(NOW);
        jdbc.update("INSERT INTO device_registry (tenant_id, terminal_id, device_type, protocol, "
                        + "certificate_fingerprint, certificate_serial_number, certificate_not_after, status, "
                        + "create_time, update_time) VALUES (?, ?, 'CONSUMPTION', 'HTTP_JSON', ?, '01A4F0', ?, "
                        + "'ACTIVE', ?, ?)",
                TENANT_ID, TERMINAL_ID, "a".repeat(64), Timestamp.from(Instant.parse("2030-11-27T00:00:00Z")),
                timestamp, timestamp);
    }

    private static void insertLegacyCursor(JdbcTemplate jdbc) {
        Timestamp timestamp = Timestamp.from(NOW);
        jdbc.update("INSERT INTO device_event_sequence (tenant_id, terminal_id, next_expected_local_seq_no, "
                        + "create_time, update_time) VALUES (?, ?, 99, ?, ?)",
                TENANT_ID, TERMINAL_ID, timestamp, timestamp);
    }

    private static void insertEvent(JdbcTemplate jdbc, String messageId, long sequence) {
        Timestamp timestamp = Timestamp.from(NOW);
        jdbc.update("INSERT INTO device_inbox (tenant_id, terminal_id, message_id, local_seq_no, schema_version, "
                        + "payload_digest, event_type, issued_at, occurred_at, payload_json, receipt_status, received_at, "
                        + "create_time, update_time) VALUES (?, ?, ?, ?, 1, ?, 'CONSUMPTION', ?, ?, '{}', 'RECEIVED', ?, ?, ?)",
                TENANT_ID, TERMINAL_ID, messageId, sequence, "b".repeat(64), timestamp, timestamp, timestamp,
                timestamp, timestamp);
    }

    private static void insertHeartbeat(JdbcTemplate jdbc, String messageId, long sequence) {
        Timestamp timestamp = Timestamp.from(NOW);
        jdbc.update("INSERT INTO device_heartbeat (tenant_id, terminal_id, message_id, local_seq_no, payload_digest, "
                        + "schema_version, protocol_version, firmware_version, issued_at, received_at, receipt_status, "
                        + "create_time, update_time) VALUES (?, ?, ?, ?, ?, 1, 'HTTP_JSON_V1', 'sim-1.0', ?, ?, "
                        + "'ACCEPTED', ?, ?)",
                TENANT_ID, TERMINAL_ID, messageId, sequence, "c".repeat(64), timestamp, timestamp, timestamp, timestamp);
    }

    private static void insertShadowReport(JdbcTemplate jdbc, String messageId, long sequence) {
        Timestamp timestamp = Timestamp.from(NOW);
        jdbc.update("INSERT INTO device_shadow_report (tenant_id, terminal_id, message_id, local_seq_no, "
                        + "reported_version, reported_state_json, reported_digest, receipt_status, received_at, "
                        + "create_time, update_time) VALUES (?, ?, ?, ?, 1, '{}', ?, 'ACCEPTED', ?, ?, ?)",
                TENANT_ID, TERMINAL_ID, messageId, sequence, "d".repeat(64), timestamp, timestamp, timestamp);
    }
}
