package com.onecard.device.mapper;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.sql.Timestamp;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class DeviceCertificateMapperLifecycleTest {

    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");

    @Test
    void acceptsCurrentAndOverlappingCertificatesAndRejectsExpiredOrRevokedCertificates() {
        SingleConnectionDataSource dataSource = new SingleConnectionDataSource(
                "jdbc:h2:mem:device_certificate_lifecycle;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
        try {
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            jdbc.execute("CREATE TABLE device_registry (tenant_id VARCHAR(64), terminal_id VARCHAR(128), "
                    + "status VARCHAR(32), certificate_fingerprint VARCHAR(64))");
            jdbc.execute("CREATE TABLE device_certificate (tenant_id VARCHAR(64), terminal_id VARCHAR(128), "
                    + "certificate_fingerprint VARCHAR(64), certificate_not_after TIMESTAMP, "
                    + "lifecycle_status VARCHAR(32), overlap_until TIMESTAMP)");
            jdbc.update("INSERT INTO device_registry VALUES ('school-a', 'controller-1', 'ACTIVE', 'current')");
            insertCertificate(jdbc, "current", NOW.plusSeconds(60), "CURRENT", null);
            insertCertificate(jdbc, "expired", NOW.minusSeconds(1), "CURRENT", null);
            insertCertificate(jdbc, "revoked", NOW.plusSeconds(60), "REVOKED", null);
            insertCertificate(jdbc, "overlap", NOW.plusSeconds(60), "REPLACED", NOW.plusSeconds(30));
            insertCertificate(jdbc, "overlap-ended", NOW.plusSeconds(60), "REPLACED", NOW.minusSeconds(1));
            DeviceCertificateMapper mapper = new DeviceCertificateMapper(jdbc);

            assertThat(mapper.matchesForProtocol("school-a", "controller-1", "current", NOW)).isTrue();
            assertThat(mapper.matchesForProtocol("school-a", "controller-1", "expired", NOW)).isFalse();
            assertThat(mapper.matchesForProtocol("school-a", "controller-1", "revoked", NOW)).isFalse();
            assertThat(mapper.matchesForProtocol("school-a", "controller-1", "overlap", NOW)).isTrue();
            assertThat(mapper.matchesForProtocol("school-a", "controller-1", "overlap-ended", NOW)).isFalse();
        } finally {
            dataSource.destroy();
        }
    }

    private static void insertCertificate(JdbcTemplate jdbc, String fingerprint, Instant notAfter,
            String lifecycleStatus, Instant overlapUntil) {
        jdbc.update("INSERT INTO device_certificate VALUES ('school-a', 'controller-1', ?, ?, ?, ?)",
                fingerprint, Timestamp.from(notAfter), lifecycleStatus,
                overlapUntil == null ? null : Timestamp.from(overlapUntil));
    }
}
