package com.onecard.device.service;

import com.onecard.device.api.dto.DeviceEventType;
import com.onecard.device.entity.DeviceOutboxType;
import com.onecard.device.mapper.DeviceHeartbeatMapper;
import com.onecard.device.mapper.DeviceOutboxMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DeviceOperationalMetricsServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");

    @Test
    void refreshesLowCardinalityConnectionAndOutboxGauges() {
        DeviceHeartbeatMapper heartbeatMapper = mock(DeviceHeartbeatMapper.class);
        DeviceOutboxMapper outboxMapper = mock(DeviceOutboxMapper.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        when(heartbeatMapper.countOnlineConnections(NOW.minusSeconds(90))).thenReturn(3L);
        when(outboxMapper.countPending()).thenReturn(2L);
        when(outboxMapper.countManualReview()).thenReturn(1L);
        when(outboxMapper.oldestPendingAgeSeconds()).thenReturn(45L);
        DeviceOperationalMetricsService service = new DeviceOperationalMetricsService(heartbeatMapper, outboxMapper,
                meterRegistry, Clock.fixed(NOW, ZoneOffset.UTC), 90);

        service.refresh();

        assertThat(meterRegistry.get("onecard_device_connected_devices").gauge().value()).isEqualTo(3);
        assertThat(meterRegistry.get("onecard_device_outbox_pending_events").gauge().value()).isEqualTo(2);
        assertThat(meterRegistry.get("onecard_device_outbox_manual_review_events").gauge().value()).isEqualTo(1);
        assertThat(meterRegistry.get("onecard_device_outbox_oldest_pending_age_seconds").gauge().value())
                .isEqualTo(45);
    }

    @Test
    void recordsTheObservedDurationFromBacklogToEmptyOutbox() {
        DeviceHeartbeatMapper heartbeatMapper = mock(DeviceHeartbeatMapper.class);
        DeviceOutboxMapper outboxMapper = mock(DeviceOutboxMapper.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenReturn(NOW, NOW.plusSeconds(30));
        when(heartbeatMapper.countOnlineConnections(NOW.minusSeconds(90))).thenReturn(0L);
        when(heartbeatMapper.countOnlineConnections(NOW.plusSeconds(30).minusSeconds(90))).thenReturn(0L);
        when(outboxMapper.countPending()).thenReturn(1L, 0L);
        when(outboxMapper.countManualReview()).thenReturn(0L, 0L);
        when(outboxMapper.oldestPendingAgeSeconds()).thenReturn(10L, 0L);
        DeviceOperationalMetricsService service = new DeviceOperationalMetricsService(heartbeatMapper, outboxMapper,
                meterRegistry, clock, 90);

        service.refresh();
        service.refresh();

        assertThat(meterRegistry.get("onecard_device_outbox_recovery_drain").timer().count()).isEqualTo(1);
        assertThat(meterRegistry.get("onecard_device_outbox_recovery_drain").timer()
                .totalTime(java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(30);
    }

    @Test
    void readsConnectionAndOutboxMetricsFromTheMigratedSchema() {
        String database = "device_operational_metrics_" + UUID.randomUUID().toString().replace("-", "");
        SingleConnectionDataSource dataSource = new SingleConnectionDataSource(
                "jdbc:h2:mem:" + database + ";MODE=MySQL", "sa", "", true);
        try {
            Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            Instant metricsNow = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
            insertRegistry(jdbc, "terminal-online", "ACTIVE");
            insertRegistry(jdbc, "terminal-expired", "ACTIVE");
            insertRegistry(jdbc, "terminal-suspended", "SUSPENDED");
            insertConnection(jdbc, "terminal-online", metricsNow.minusSeconds(30));
            insertConnection(jdbc, "terminal-expired", metricsNow.minusSeconds(180));
            insertConnection(jdbc, "terminal-suspended", metricsNow.minusSeconds(30));
            DeviceOutboxMapper outboxMapper = new DeviceOutboxMapper(jdbc);
            assertThat(outboxMapper.oldestPendingAgeSeconds()).isZero();
            insertOutbox(jdbc, "terminal-online", "PENDING", metricsNow.minusSeconds(45));
            insertOutbox(jdbc, "terminal-online", "MANUAL_REVIEW", metricsNow.minusSeconds(90));
            SimpleMeterRegistry registry = new SimpleMeterRegistry();
            DeviceOperationalMetricsService service = new DeviceOperationalMetricsService(
                    new DeviceHeartbeatMapper(jdbc), outboxMapper, registry, Clock.fixed(metricsNow, ZoneOffset.UTC), 90);

            service.refresh();

            assertThat(registry.get("onecard_device_connected_devices").gauge().value()).isEqualTo(1);
            assertThat(registry.get("onecard_device_outbox_pending_events").gauge().value()).isEqualTo(1);
            assertThat(registry.get("onecard_device_outbox_manual_review_events").gauge().value()).isEqualTo(1);
            assertThat(registry.get("onecard_device_outbox_oldest_pending_age_seconds").gauge().value())
                    .isBetween(45.0, 47.0);

            insertOutbox(jdbc, "terminal-online", DeviceEventType.ACCESS, "PENDING", metricsNow.minusSeconds(60));
            insertOutbox(jdbc, "terminal-online", DeviceEventType.VERIFICATION, "PENDING", metricsNow.minusSeconds(90));
            insertOutbox(jdbc, "terminal-online", DeviceOutboxType.DEVICE_STATE, "PENDING", metricsNow.minusSeconds(30));
            insertOutbox(jdbc, "terminal-online", DeviceOutboxType.DEVICE_COMMAND, "PENDING", metricsNow.minusSeconds(20));
            assertThat(outboxMapper.pending(2, metricsNow)).extracting(pending -> pending.event().eventType())
                    .containsExactly(DeviceOutboxType.CONSUMPTION, DeviceOutboxType.VERIFICATION);
            assertThat(outboxMapper.pendingDeviceState(10, metricsNow)).extracting(pending -> pending.event().eventType())
                    .containsExactly(DeviceOutboxType.DEVICE_STATE);
            assertThat(outboxMapper.pendingCommands(10, metricsNow)).extracting(pending -> pending.event().eventType())
                    .containsExactly(DeviceOutboxType.DEVICE_COMMAND);
            assertThat(outboxMapper.pendingBackground(10, metricsNow)).extracting(pending -> pending.event().eventType())
                    .containsExactly(DeviceOutboxType.VERIFICATION, DeviceOutboxType.ACCESS);
        } finally {
            dataSource.destroy();
        }
    }

    @Test
    void calculatesPendingAgeFromDatabaseClockWhenApplicationClockDiffers() {
        String database = "device_operational_metrics_clock_" + UUID.randomUUID().toString().replace("-", "");
        SingleConnectionDataSource dataSource = new SingleConnectionDataSource(
                "jdbc:h2:mem:" + database + ";MODE=MySQL", "sa", "", true);
        try {
            Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            Instant databaseNow = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
            insertRegistry(jdbc, "terminal-clock-skew", "ACTIVE");
            insertOutbox(jdbc, "terminal-clock-skew", "PENDING", databaseNow.minusSeconds(120));

            SimpleMeterRegistry registry = new SimpleMeterRegistry();
            DeviceOperationalMetricsService service = new DeviceOperationalMetricsService(
                    new DeviceHeartbeatMapper(jdbc), new DeviceOutboxMapper(jdbc), registry,
                    Clock.fixed(databaseNow.minusSeconds(8 * 60 * 60), ZoneOffset.UTC), 90);

            service.refresh();

            assertThat(registry.get("onecard_device_outbox_oldest_pending_age_seconds").gauge().value())
                    .isBetween(120.0, 122.0);
        } finally {
            dataSource.destroy();
        }
    }

    @Test
    void retainsTheLastGaugeValuesAndCountsRefreshFailures() {
        DeviceHeartbeatMapper heartbeatMapper = mock(DeviceHeartbeatMapper.class);
        DeviceOutboxMapper outboxMapper = mock(DeviceOutboxMapper.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        when(heartbeatMapper.countOnlineConnections(NOW.minusSeconds(90)))
                .thenThrow(new DataAccessResourceFailureException("database unavailable"));
        DeviceOperationalMetricsService service = new DeviceOperationalMetricsService(heartbeatMapper, outboxMapper,
                meterRegistry, Clock.fixed(NOW, ZoneOffset.UTC), 90);

        service.refresh();

        assertThat(meterRegistry.get("onecard_device_connected_devices").gauge().value()).isZero();
        assertThat(meterRegistry.counter("onecard_device_operational_metrics_refresh_failures_total").count())
                .isEqualTo(1);
    }

    private static void insertRegistry(JdbcTemplate jdbc, String terminalId, String status) {
        Timestamp now = Timestamp.from(NOW);
        jdbc.update("INSERT INTO device_registry (tenant_id, terminal_id, device_type, protocol, "
                        + "certificate_fingerprint, certificate_serial_number, certificate_not_after, status, "
                        + "create_time, update_time) VALUES ('school-a', ?, 'CONSUMPTION', 'HTTP_JSON', ?, '01A4F0', ?, "
                        + "?, ?, ?)", terminalId, UUID.randomUUID().toString().replace("-", "").repeat(2),
                Timestamp.from(NOW.plusSeconds(86400)), status, now, now);
    }

    private static void insertConnection(JdbcTemplate jdbc, String terminalId, Instant heartbeatAt) {
        Timestamp heartbeat = Timestamp.from(heartbeatAt);
        jdbc.update("INSERT INTO device_connection_state (tenant_id, terminal_id, last_message_id, "
                        + "last_local_seq_no, protocol_version, firmware_version, last_heartbeat_at, create_time, "
                        + "update_time) VALUES ('school-a', ?, ?, 1, 'HTTP_JSON_V1', 'sim-1.0', ?, ?, ?)",
                terminalId, UUID.randomUUID().toString(), heartbeat, heartbeat, heartbeat);
    }

    private static void insertOutbox(JdbcTemplate jdbc, String terminalId, String status, Instant createdAt) {
        insertOutbox(jdbc, terminalId, DeviceEventType.CONSUMPTION, status, createdAt);
    }

    private static void insertOutbox(JdbcTemplate jdbc, String terminalId, DeviceEventType eventType, String status,
            Instant createdAt) {
        insertOutbox(jdbc, terminalId, eventType.name(), status, createdAt);
    }

    private static void insertOutbox(JdbcTemplate jdbc, String terminalId, DeviceOutboxType eventType, String status,
            Instant createdAt) {
        insertOutbox(jdbc, terminalId, eventType.name(), status, createdAt);
    }

    private static void insertOutbox(JdbcTemplate jdbc, String terminalId, String eventType, String status,
            Instant createdAt) {
        Timestamp timestamp = Timestamp.from(createdAt);
        jdbc.update("INSERT INTO device_outbox (event_id, tenant_id, terminal_id, message_id, local_seq_no, "
                        + "event_type, schema_version, payload_json, occurred_at, delivery_status, attempts, "
                        + "next_attempt_at, create_time, update_time) "
                        + "VALUES (?, 'school-a', ?, ?, 1, ?, 1, '{}', ?, ?, 1, ?, ?, ?)",
                UUID.randomUUID().toString(), terminalId, UUID.randomUUID().toString(), eventType, timestamp,
                status, timestamp, timestamp, timestamp);
    }
}
