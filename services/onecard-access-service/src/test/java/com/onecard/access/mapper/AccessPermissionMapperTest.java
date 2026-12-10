package com.onecard.access.mapper;

import com.onecard.access.api.dto.AccessPermissionDTO;
import com.onecard.access.api.dto.AccessPermissionStatus;
import com.onecard.access.service.AccessSnapshotBuilder;
import com.onecard.access.service.AccessPermissionSyncService;
import com.onecard.access.service.AccessSecurityAuditEventService;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class AccessPermissionMapperTest {

    @Test
    void acceptsNewerSourceRevisionsAndKeepsOlderAndConflictingRevisionsFromOverwriting() throws Exception {
        SingleConnectionDataSource dataSource = dataSource("access_permission_revision");
        try {
            Flyway flyway = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load();
            assertThat(flyway.migrate().migrationsExecuted).isEqualTo(13);

            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            AccessPermissionSyncService service = service(jdbc);

            assertThat(service.synchronize(permission(3, AccessPermissionStatus.ACTIVE)))
                    .isEqualTo(AccessPermissionMapper.Decision.APPLIED);
            assertThat(service.synchronize(permission(3, AccessPermissionStatus.ACTIVE)))
                    .isEqualTo(AccessPermissionMapper.Decision.DUPLICATE);
            assertThat(service.synchronize(permission(3, AccessPermissionStatus.REVOKED)))
                    .isEqualTo(AccessPermissionMapper.Decision.CONFLICT);
            assertThat(service.synchronize(permission(2, AccessPermissionStatus.REVOKED)))
                    .isEqualTo(AccessPermissionMapper.Decision.STALE);
            assertThat(service.synchronize(permission(4, AccessPermissionStatus.REVOKED)))
                    .isEqualTo(AccessPermissionMapper.Decision.APPLIED);
            assertThat(service.synchronize(permission(4, AccessPermissionStatus.REVOKED)))
                    .isEqualTo(AccessPermissionMapper.Decision.DUPLICATE);

            assertThat(jdbc.queryForObject("SELECT source_revision FROM access_permission", Long.class)).isEqualTo(4L);
            assertThat(jdbc.queryForObject("SELECT status FROM access_permission", String.class)).isEqualTo("REVOKED");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_security_audit_event "
                    + "WHERE event_type = 'REVOCATION'", Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_security_audit_event "
                    + "WHERE event_type = 'REVOCATION' AND scope_ref = 'north-gate'", Integer.class)).isEqualTo(1);
        } finally {
            dataSource.destroy();
        }
    }

    @Test
    void scopesPermissionIdentityByTenantAndSource() throws Exception {
        SingleConnectionDataSource dataSource = dataSource("access_permission_scope");
        try {
            Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            AccessPermissionSyncService service = service(jdbc);

            service.synchronize(permission("school-a", "school-personnel-master", 1, AccessPermissionStatus.ACTIVE));
            service.synchronize(permission("school-b", "school-personnel-master", 1, AccessPermissionStatus.ACTIVE));

            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_permission", Integer.class)).isEqualTo(2);
        } finally {
            dataSource.destroy();
        }
    }

    @Test
    void buildsACompleteSnapshotFromActivePermissionsWhoseWindowsOverlapTheOfflinePeriod() throws Exception {
        SingleConnectionDataSource dataSource = dataSource("access_snapshot_builder");
        try {
            Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            AccessPermissionMapper mapper = new AccessPermissionMapper(jdbc);
            AccessPermissionSyncService syncService = service(jdbc);
            Instant issuedAt = Instant.parse("2026-12-08T12:00:00Z");
            Instant expiresAt = Instant.parse("2026-12-08T13:00:00Z");

            syncService.synchronize(permission("subject-a", "grant-a", 1, AccessPermissionStatus.ACTIVE,
                    Instant.parse("2026-12-08T11:00:00Z"), Instant.parse("2026-12-08T13:30:00Z")));
            syncService.synchronize(permission("subject-b", "grant-b", 2, AccessPermissionStatus.ACTIVE,
                    Instant.parse("2026-12-08T12:30:00Z"), Instant.parse("2026-12-08T14:00:00Z")));
            syncService.synchronize(permission("subject-c", "grant-c", 3, AccessPermissionStatus.ACTIVE,
                    Instant.parse("2026-12-08T13:00:00Z"), Instant.parse("2026-12-08T14:00:00Z")));
            syncService.synchronize(permission("subject-d", "grant-d", 4, AccessPermissionStatus.REVOKED,
                    Instant.parse("2026-12-08T11:00:00Z"), Instant.parse("2026-12-08T14:00:00Z")));
            syncService.synchronize(permission("subject-e", "grant-e", 5, AccessPermissionStatus.ACTIVE,
                    Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T11:59:59Z")));

            var snapshot = new AccessSnapshotBuilder(mapper,
                    Clock.fixed(issuedAt, ZoneOffset.UTC)).build("school-a", "north-gate", 7, Duration.ofHours(1));

            assertThat(snapshot.issuedAt()).isEqualTo(issuedAt);
            assertThat(snapshot.expiresAt()).isEqualTo(expiresAt);
            assertThat(snapshot.grants()).extracting("subjectRef").containsExactly("subject-a", "subject-b");
            assertThat(snapshot.grants()).extracting("sourceRevision").containsExactly(1L, 2L);
        } finally {
            dataSource.destroy();
        }
    }

    private static SingleConnectionDataSource dataSource(String databaseName) {
        return new SingleConnectionDataSource(
                "jdbc:h2:mem:" + databaseName + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
    }

    private static AccessPermissionSyncService service(JdbcTemplate jdbc) {
        AccessSecurityAuditEventMapper auditMapper = new AccessSecurityAuditEventMapper(jdbc);
        AccessSecurityAuditEventService auditService = new AccessSecurityAuditEventService(auditMapper);
        return new AccessPermissionSyncService(new AccessPermissionMapper(jdbc), auditService,
                new com.onecard.access.mapper.AccessSnapshotRefreshMapper(jdbc), JsonMapper.builder().build(),
                Clock.fixed(Instant.parse("2026-12-08T12:00:00Z"), ZoneOffset.UTC));
    }

    private static AccessPermissionDTO permission(long revision, AccessPermissionStatus status) {
        return permission("school-a", "school-personnel-master", revision, status);
    }

    private static AccessPermissionDTO permission(String tenantId, String sourceSystem, long revision,
            AccessPermissionStatus status) {
        return new AccessPermissionDTO(tenantId, sourceSystem, "subject-1", "grant-1", "north-gate", revision,
                Instant.parse("2026-12-08T00:00:00Z"), Instant.parse("2026-12-09T00:00:00Z"), status);
    }

    private static AccessPermissionDTO permission(String subjectRef, String permissionRef, long revision,
            AccessPermissionStatus status, Instant validFrom, Instant validUntil) {
        return new AccessPermissionDTO("school-a", "school-personnel-master", subjectRef, permissionRef,
                "north-gate", revision, validFrom, validUntil, status);
    }
}
