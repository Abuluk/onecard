package com.onecard.access.service;

import com.onecard.access.mapper.AccessAuditArchiveMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AccessAuditArchiveServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-11T00:00:00Z");
    private static final Instant RANGE_START = Instant.parse("2020-01-01T00:00:00Z");
    private static final Instant RANGE_END = Instant.parse("2020-01-02T00:00:00Z");

    @Test
    void archivesAllAuditCategoriesWithAnImmutableVersionAndRestoresVerifiedContent() throws Exception {
        TestContext context = context("access_audit_archive_success");
        AtomicReference<byte[]> storedContent = new AtomicReference<>();
        try {
            seedRetentionPolicy(context.jdbc());
            seedAuditEvents(context.jdbc());
            when(context.objectStore().putComplianceObject(anyString(), any(byte[].class), anyString(), any()))
                    .thenAnswer(invocation -> {
                        byte[] content = invocation.getArgument(1);
                        String digest = invocation.getArgument(2);
                        storedContent.set(content.clone());
                        assertThat(digest).isEqualTo(sha256(content));
                        return new AccessAuditArchiveObjectStore.StoredArchive(invocation.getArgument(0), "version-1");
                    });
            when(context.objectStore().readVersion(anyString(), anyString()))
                    .thenAnswer(invocation -> storedContent.get().clone());

            var archive = context.transactions().execute(transaction -> context.service().archiveRange("school-a",
                    RANGE_START, RANGE_END, "archive-admin"));

            assertThat(archive.recordCount()).isEqualTo(3);
            assertThat(archive.requestedBy()).isEqualTo("archive-admin");
            assertThat(archive.objectVersionId()).isEqualTo("version-1");
            assertThat(archive.contentDigest()).isEqualTo(sha256(storedContent.get()));
            assertThat(archive.retainUntil()).isAfter(NOW);
            var restoration = context.service().restore("school-a", archive.archiveId());
            assertThat(restoration.payload().securityEvents()).hasSize(1);
            assertThat(restoration.payload().policyEvents()).hasSize(1);
            assertThat(restoration.payload().deliveryEvents()).hasSize(1);

            var replay = context.transactions().execute(transaction -> context.service().archiveRange("school-a",
                    RANGE_START, RANGE_END, "archive-admin"));
            assertThat(replay.archiveId()).isEqualTo(archive.archiveId());
            verify(context.objectStore(), times(1)).putComplianceObject(anyString(), any(byte[].class), anyString(), any());
        } finally {
            context.dataSource().destroy();
        }
    }

    @Test
    void rejectsAWindowThatHasNotCompletedOnlineRetention() throws Exception {
        TestContext context = context("access_audit_archive_too_recent");
        try {
            seedRetentionPolicy(context.jdbc());
            Instant recentStart = NOW.minusSeconds(3600);
            Instant recentEnd = NOW.minusSeconds(1800);

            assertThatThrownBy(() -> context.transactions().execute(transaction -> context.service()
                    .archiveRange("school-a", recentStart, recentEnd, "archive-admin")))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("online retention period");
        } finally {
            context.dataSource().destroy();
        }
    }

    @Test
    void rejectsRestorationWhenStoredBytesDoNotMatchTheArchiveDigest() throws Exception {
        TestContext context = context("access_audit_archive_tampered");
        try {
            seedRetentionPolicy(context.jdbc());
            seedAuditEvents(context.jdbc());
            byte[] original = "archive-content".getBytes(StandardCharsets.UTF_8);
            when(context.objectStore().putComplianceObject(anyString(), any(byte[].class), anyString(), any()))
                    .thenReturn(new AccessAuditArchiveObjectStore.StoredArchive("key", "version-1"));
            when(context.objectStore().readVersion(anyString(), anyString()))
                    .thenReturn("tampered-content".getBytes(StandardCharsets.UTF_8));

            var archive = context.transactions().execute(transaction -> context.service().archiveRange("school-a",
                    RANGE_START, RANGE_END, "archive-admin"));

            assertThat(archive.contentDigest()).isNotEqualTo(sha256(original));
            assertThatThrownBy(() -> context.service().restore("school-a", archive.archiveId()))
                    .isInstanceOf(AccessAuditArchiveException.class)
                    .hasMessageContaining("digest");
        } finally {
            context.dataSource().destroy();
        }
    }

    private static TestContext context(String databaseName) {
        SingleConnectionDataSource dataSource = new SingleConnectionDataSource(
                "jdbc:h2:mem:" + databaseName + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        AccessAuditArchiveObjectStore objectStore = mock(AccessAuditArchiveObjectStore.class);
        AccessAuditArchiveService service = new AccessAuditArchiveService(new AccessAuditArchiveMapper(jdbc),
                objectStore, JsonMapper.builder().build(), Clock.fixed(NOW, ZoneOffset.UTC));
        return new TestContext(dataSource, jdbc, objectStore, service,
                new TransactionTemplate(new DataSourceTransactionManager(dataSource)));
    }

    private static void seedRetentionPolicy(JdbcTemplate jdbc) {
        jdbc.update("INSERT INTO access_audit_retention_policy (policy_id, policy_version, online_retention_days, "
                        + "archive_retention_days, archive_mode, event_categories_json, evidence_reference, "
                        + "effective_at) VALUES ('PHASE7_TEST_RETENTION', 1, 1825, 3650, 'WORM_OBJECT_LOCK', ?, ?, ?)",
                "[\"REVOCATION\",\"FIRE_RELEASE\",\"SNAPSHOT_EXPIRY\",\"CONSUMPTION_FREEZE\","
                        + "\"PASSAGE_DECISION\",\"KEY_ROTATION\"]",
                "phase7-test-retention", java.sql.Timestamp.from(NOW.minusSeconds(3600)));
    }

    private static void seedAuditEvents(JdbcTemplate jdbc) {
        Instant occurredAt = Instant.parse("2020-01-01T12:00:00Z");
        jdbc.update("INSERT INTO access_security_audit_event (tenant_id, event_id, source_id, actor_id, event_type, "
                        + "outcome, scope_ref, reason_code, occurred_at, received_at, payload_hash, event_hash) "
                        + "VALUES ('school-a', ?, 'controller-1', 'controller-1', 'REVOCATION', 'APPLIED', "
                        + "'north-zone', 'SOURCE_REVOCATION', ?, ?, ?, ?)", UUID.randomUUID().toString(),
                java.sql.Timestamp.from(occurredAt), java.sql.Timestamp.from(occurredAt), "a".repeat(64),
                "b".repeat(64));
        jdbc.update("INSERT INTO access_door_policy_audit_event (event_id, tenant_id, door_type, security_zone, "
                        + "event_sequence, policy_version, event_type, actor_id, occurred_at, payload_hash, "
                        + "previous_hash, event_hash, event_payload) VALUES (?, 'school-a', 'EGRESS_ROUTE', "
                        + "'north-zone', 1, 1, 'POLICY_PUBLISHED', 'security-admin', ?, ?, NULL, ?, '{}')",
                UUID.randomUUID().toString(), java.sql.Timestamp.from(occurredAt), "c".repeat(64), "d".repeat(64));
        String snapshotId = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO access_policy_snapshot (snapshot_id, tenant_id, scope_ref, version, issued_at, "
                        + "expires_at, content_digest, payload_json) VALUES (?, 'school-a', 'north-zone', 1, ?, ?, ?, '{}')",
                snapshotId, java.sql.Timestamp.from(occurredAt), java.sql.Timestamp.from(NOW.plusSeconds(3600)),
                "2".repeat(64));
        String deliveryId = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO access_snapshot_delivery (delivery_id, tenant_id, idempotency_key, request_hash, "
                        + "door_id, device_id, scope_ref, snapshot_id, snapshot_version, snapshot_digest, "
                        + "signed_snapshot_json, expires_at, delivery_status, delivery_attempts, next_attempt_at) "
                        + "VALUES (?, 'school-a', 'archive-delivery', ?, 'door-1', 'controller-1', 'north-zone', ?, "
                        + "1, ?, '{}', ?, 'PENDING', 0, ?)", deliveryId, "1".repeat(64), snapshotId,
                "2".repeat(64), java.sql.Timestamp.from(NOW.plusSeconds(60)), java.sql.Timestamp.from(NOW));
        jdbc.update("INSERT INTO access_snapshot_delivery_audit (event_id, tenant_id, door_id, delivery_id, "
                        + "event_sequence, event_source, actor_ref, event_type, occurred_at, event_payload_json, "
                        + "payload_hash, previous_hash, event_hash) VALUES (?, 'school-a', 'door-1', ?, 1, 'worker', "
                        + "'test-actor', 'SNAPSHOT_QUEUED', ?, '{}', ?, NULL, ?)", UUID.randomUUID().toString(),
                deliveryId, java.sql.Timestamp.from(occurredAt), "e".repeat(64), "f".repeat(64));
    }

    private static String sha256(byte[] content) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    }

    private record TestContext(SingleConnectionDataSource dataSource, JdbcTemplate jdbc,
            AccessAuditArchiveObjectStore objectStore, AccessAuditArchiveService service,
            TransactionTemplate transactions) {
    }
}
