package com.onecard.device;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeviceRegistryMigrationTest {

    @Test
    void createsRegistryAndCommandSchemaWithTenantAndCertificateUniqueness() {
        String database = "device_registry_" + UUID.randomUUID().toString().replace("-", "");
        SingleConnectionDataSource dataSource = new SingleConnectionDataSource(
                "jdbc:h2:mem:" + database + ";MODE=MySQL", "sa", "", true);
        try {
            Flyway flyway = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load();
            flyway.migrate();
            assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("13");
            assertThat(flyway.migrate().migrationsExecuted).isZero();
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            String fingerprint = "a".repeat(64);
            insert(jdbc, "school-a", "terminal-a", fingerprint);

            assertThatThrownBy(() -> insert(jdbc, "school-a", "terminal-a", "b".repeat(64)))
                    .isInstanceOf(RuntimeException.class);
            assertThatThrownBy(() -> insert(jdbc, "school-b", "terminal-b", fingerprint))
                    .isInstanceOf(RuntimeException.class);
            assertThatThrownBy(() -> jdbc.update("UPDATE device_registry SET status = 'UNKNOWN' "
                    + "WHERE tenant_id = ? AND terminal_id = ?", "school-a", "terminal-a"))
                    .isInstanceOf(RuntimeException.class);

            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_registry", Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_certificate", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_inbox", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_event_sequence", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_nonce", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_audit_event", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_management_operation", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_command", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_command_sequence", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns "
                    + "WHERE table_name = 'DEVICE_CERTIFICATE' AND column_name = 'OVERLAP_UNTIL'", Integer.class))
                    .isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_heartbeat", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_connection_state", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_shadow", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_shadow_operation", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_outbox", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_shadow_report", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_message_sequence", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_message_identity", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_activation_proof", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables "
                    + "WHERE table_name = 'DEVICE_COMMAND_DELIVERY'", Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables "
                    + "WHERE table_name = 'DEVICE_OUTBOX_REPLAY_OPERATION'", Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns "
                    + "WHERE table_name = 'DEVICE_COMMAND' AND column_name = 'DELIVERY_ATTEMPTS'", Integer.class))
                    .isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns "
                    + "WHERE table_name = 'DEVICE_CONNECTION_STATE' AND column_name = 'OFFLINE_AUDITED_FOR'",
                    Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.indexes "
                    + "WHERE table_name = 'DEVICE_CONNECTION_STATE' AND index_name = 'IDX_DEVICE_CONNECTION_HEARTBEAT'",
                    Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.indexes "
                    + "WHERE table_name = 'DEVICE_OUTBOX' AND index_name = 'IDX_DEVICE_OUTBOX_STATUS_CREATED'",
                    Integer.class)).isEqualTo(1);
        } finally {
            dataSource.destroy();
        }
    }

    private static void insert(JdbcTemplate jdbc, String tenantId, String terminalId, String fingerprint) {
        Instant now = Instant.parse("2026-11-27T00:00:00Z");
        jdbc.update("INSERT INTO device_registry (tenant_id, terminal_id, device_type, protocol, "
                        + "certificate_fingerprint, certificate_serial_number, certificate_not_after, status, "
                        + "create_time, update_time) VALUES (?, ?, 'CONSUMPTION', 'HTTP_JSON', ?, '01A4F0', ?, "
                        + "'REGISTERED', ?, ?)",
                tenantId, terminalId, fingerprint,
                java.sql.Timestamp.from(Instant.parse("2030-11-27T00:00:00Z")),
                java.sql.Timestamp.from(now), java.sql.Timestamp.from(now));
    }
}
