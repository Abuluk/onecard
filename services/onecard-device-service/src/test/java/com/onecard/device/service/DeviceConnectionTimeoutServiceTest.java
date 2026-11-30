package com.onecard.device.service;

import com.onecard.device.entity.DeviceConnectionRecord;
import com.onecard.device.mapper.DeviceHeartbeatMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
        "onecard.device.connection.monitor.enabled=true",
        "onecard.device.connection.monitor.poll-delay-ms=3600000",
        "onecard.device.connection.monitor.batch-size=10",
        "onecard.security.issuer-uri=http://issuer.test/realms/onecard-dev",
        "onecard.security.audience=onecard-device-service",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://127.0.0.1:1/jwks"
})
@ActiveProfiles("test")
class DeviceConnectionTimeoutServiceTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DeviceHeartbeatMapper heartbeatMapper;

    @Autowired
    private DeviceConnectionTimeoutService timeoutService;

    private String tenantId;
    private final String terminalId = "terminal-timeout-monitor";
    private Instant lastHeartbeatAt;

    @BeforeEach
    void setUp() {
        tenantId = "monitor-" + UUID.randomUUID().toString().replace("-", "");
        lastHeartbeatAt = Instant.now().minusSeconds(120).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        Timestamp now = Timestamp.from(Instant.now());
        String fingerprint = UUID.randomUUID().toString().replace("-", "");
        fingerprint += fingerprint;
        jdbc.update("INSERT INTO device_registry (tenant_id, terminal_id, device_type, protocol, "
                        + "certificate_fingerprint, certificate_serial_number, certificate_not_after, status, "
                        + "create_time, update_time) VALUES (?, ?, 'CONSUMPTION', 'HTTP_JSON', ?, '01A4F0', ?, "
                        + "'ACTIVE', ?, ?)",
                tenantId, terminalId, fingerprint,
                Timestamp.from(Instant.now().plusSeconds(3600)), now, now);
        jdbc.update("INSERT INTO device_connection_state (tenant_id, terminal_id, last_message_id, last_local_seq_no, "
                        + "protocol_version, firmware_version, last_heartbeat_at, create_time, update_time) "
                        + "VALUES (?, ?, ?, 1, 'HTTP_JSON_V1', 'sim-1.0', ?, ?, ?)",
                tenantId, terminalId, UUID.randomUUID().toString(), Timestamp.from(lastHeartbeatAt), now, now);
    }

    @Test
    void recordsOneTimeoutPerHeartbeatAndAllowsANewTimeoutAfterReconnect() {
        timeoutService.recordExpiredConnections();
        timeoutService.recordExpiredConnections();

        assertThat(auditCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT offline_audited_for FROM device_connection_state "
                + "WHERE tenant_id = ? AND terminal_id = ?", Timestamp.class, tenantId, terminalId).toInstant())
                .isEqualTo(lastHeartbeatAt);
        Instant reconnectedAt = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        heartbeatMapper.updateConnection(new DeviceConnectionRecord(tenantId, terminalId, UUID.randomUUID(), 2,
                "HTTP_JSON_V1", "sim-1.0", reconnectedAt), reconnectedAt);
        timeoutService.recordExpiredConnections();
        assertThat(auditCount()).isEqualTo(1);

        Instant timedOutAgain = Instant.now().minusSeconds(120)
                .truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        jdbc.update("UPDATE device_connection_state SET last_heartbeat_at = ?, offline_audited_for = NULL "
                        + "WHERE tenant_id = ? AND terminal_id = ?",
                Timestamp.from(timedOutAgain), tenantId, terminalId);
        timeoutService.recordExpiredConnections();

        assertThat(auditCount()).isEqualTo(2);
    }

    @Test
    void concurrentMonitorRunsCreateOnlyOneTimeoutAudit() throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> {
                runWhenReleased(ready, start);
                return null;
            });
            var second = executor.submit(() -> {
                runWhenReleased(ready, start);
                return null;
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertThat(auditCount()).isEqualTo(1);
    }

    @Test
    void rollsBackTimeoutMarkerWhenAuditWriteFails() {
        jdbc.execute("ALTER TABLE device_audit_event ADD CONSTRAINT chk_timeout_audit_failure "
                + "CHECK (action <> 'DEVICE_DISCONNECTED')");
        try {
            assertThatThrownBy(timeoutService::recordExpiredConnections)
                    .isInstanceOf(RuntimeException.class);
        } finally {
            jdbc.execute("ALTER TABLE device_audit_event DROP CONSTRAINT chk_timeout_audit_failure");
        }

        assertThat(jdbc.queryForObject("SELECT offline_audited_for FROM device_connection_state "
                + "WHERE tenant_id = ? AND terminal_id = ?", Timestamp.class, tenantId, terminalId))
                .isNull();
        assertThat(auditCount()).isZero();
    }

    private void runWhenReleased(CountDownLatch ready, CountDownLatch start) throws InterruptedException {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Concurrent timeout scans did not start");
        }
        timeoutService.recordExpiredConnections();
    }

    private int auditCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM device_audit_event "
                + "WHERE tenant_id = ? AND terminal_id = ? AND action = 'DEVICE_DISCONNECTED'",
                Integer.class, tenantId, terminalId);
    }
}
