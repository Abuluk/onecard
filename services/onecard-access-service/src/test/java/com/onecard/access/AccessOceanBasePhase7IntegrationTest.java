package com.onecard.access;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccessOceanBasePhase7IntegrationTest {

    @Test
    @EnabledIfEnvironmentVariable(named = "PHASE7_OCEANBASE_URL", matches = "jdbc:mysql:.+")
    void migratesReadsWritesAndEnforcesAppendOnlyAuditEvents() {
        String url = System.getProperty("phase7.oceanbase.url", System.getenv("PHASE7_OCEANBASE_URL"));
        String username = System.getProperty("phase7.oceanbase.username", System.getenv("PHASE7_OCEANBASE_USERNAME"));
        String password = System.getProperty("phase7.oceanbase.password",
                System.getenv().getOrDefault("PHASE7_OCEANBASE_PASSWORD", ""));
        String applicationUsername = System.getenv("PHASE7_OCEANBASE_APP_USERNAME");
        String applicationPassword = System.getenv("PHASE7_OCEANBASE_APP_PASSWORD");
        if (applicationUsername == null || applicationPassword == null) {
            throw new IllegalStateException("The OceanBase smoke harness must provide a temporary DML account");
        }
        DriverManagerDataSource dataSource = new DriverManagerDataSource(url, username, password);
        Flyway flyway = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                .baselineOnMigrate(false).load();
        flyway.migrate();

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        installAppendOnlyTriggers(jdbc);
        DriverManagerDataSource applicationDataSource = new DriverManagerDataSource(url, applicationUsername,
                applicationPassword);
        JdbcTemplate appJdbc = new JdbcTemplate(applicationDataSource);
        Instant now = Instant.parse("2026-12-10T00:00:00Z");
        String inboxMessage = UUID.randomUUID().toString();
        String auditEvent = UUID.randomUUID().toString();
        String keyRotationEvent = UUID.randomUUID().toString();
        String policyAuditEvent = UUID.randomUUID().toString();
        String snapshotId = UUID.randomUUID().toString();
        String deliveryId = UUID.randomUUID().toString();
        String snapshotAuditId = UUID.randomUUID().toString();

        appJdbc.update("INSERT INTO device_event_inbox (tenant_id, terminal_id, message_id, local_seq_no, event_type, "
                        + "schema_version, payload_digest, event_digest, payload_json, issued_at, occurred_at, "
                        + "accepted_at) VALUES (?, ?, ?, 1, 'ACCESS', 1, ?, ?, '{}', ?, ?, ?)",
                "phase7-oceanbase", "controller-1", inboxMessage, "a".repeat(64), "b".repeat(64),
                Timestamp.from(now), Timestamp.from(now), Timestamp.from(now));
        appJdbc.update("INSERT INTO access_security_audit_event (tenant_id, event_id, source_id, actor_id, event_type, "
                        + "outcome, door_id, scope_ref, subject_ref, snapshot_version, reason_code, credential_ref, "
                        + "used_at, occurred_at, received_at, payload_hash, event_hash) "
                        + "VALUES (?, ?, ?, ?, 'PASSAGE_DECISION', 'ACCEPTED', ?, ?, ?, 1, ?, ?, ?, ?, ?, ?, ?)",
                "phase7-oceanbase", auditEvent, "controller-1", "controller-1", "door-1", "north-zone",
                "person-ref", "TEMPORARY_CREDENTIAL_USED", "credential-ref", Timestamp.from(now),
                Timestamp.from(now), Timestamp.from(now), "c".repeat(64), "d".repeat(64));
        appJdbc.update("INSERT INTO access_security_audit_event (tenant_id, event_id, source_id, actor_id, event_type, "
                        + "outcome, scope_ref, reason_code, occurred_at, received_at, payload_hash, event_hash) "
                        + "VALUES (?, ?, ?, ?, 'KEY_ROTATION', 'APPLIED', ?, ?, ?, ?, ?, ?)",
                "phase7-oceanbase", keyRotationEvent, "controller-1", "operator-1", "north-zone",
                "OLD_KEY_REVOKED", Timestamp.from(now), Timestamp.from(now), "8".repeat(64), "9".repeat(64));
        appJdbc.update("INSERT INTO access_door_policy_audit_event (event_id, tenant_id, door_type, security_zone, "
                        + "event_sequence, policy_version, event_type, actor_id, occurred_at, payload_hash, "
                        + "event_hash, event_payload) VALUES (?, ?, 'EGRESS_ROUTE', ?, 1, 0, 'POLICY_CREATED', ?, "
                        + "?, ?, ?, '{}')",
                policyAuditEvent, "phase7-oceanbase", "north-zone", "phase7-test", Timestamp.from(now),
                "e".repeat(64), "f".repeat(64));
        appJdbc.update("INSERT INTO access_policy_snapshot (snapshot_id, tenant_id, scope_ref, version, issued_at, "
                        + "expires_at, content_digest, payload_json) VALUES (?, 'phase7-oceanbase', 'north-zone', "
                        + "1, ?, ?, ?, '{}')",
                snapshotId, Timestamp.from(now), Timestamp.from(now.plusSeconds(60)), "1".repeat(64));
        appJdbc.update("INSERT INTO access_snapshot_delivery (delivery_id, tenant_id, idempotency_key, request_hash, "
                        + "door_id, device_id, scope_ref, snapshot_id, snapshot_version, snapshot_digest, "
                        + "signed_snapshot_json, expires_at, delivery_status, delivery_attempts, next_attempt_at) "
                        + "VALUES (?, 'phase7-oceanbase', 'phase7-delivery-1', ?, 'door-1', 'controller-1', "
                        + "'north-zone', ?, 1, ?, '{}', ?, 'PENDING', 0, ?)",
                deliveryId, "2".repeat(64), snapshotId, "1".repeat(64), Timestamp.from(now.plusSeconds(60)),
                Timestamp.from(now));
        appJdbc.update("INSERT INTO access_snapshot_delivery_audit (event_id, tenant_id, door_id, delivery_id, "
                        + "event_sequence, event_source, actor_ref, event_type, occurred_at, event_payload_json, "
                        + "payload_hash, event_hash) VALUES (?, 'phase7-oceanbase', 'door-1', ?, 1, 'test', 'tester', "
                        + "'SNAPSHOT_QUEUED', ?, '{}', ?, ?)",
                snapshotAuditId, deliveryId, Timestamp.from(now), "3".repeat(64), "4".repeat(64));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1", Integer.class))
                .isEqualTo(13);
        assertThat(appJdbc.queryForObject("SELECT credential_ref FROM access_security_audit_event WHERE tenant_id = ? "
                + "AND event_id = ?", String.class, "phase7-oceanbase", auditEvent)).isEqualTo("credential-ref");
        assertThat(appJdbc.queryForObject("SELECT event_type FROM access_security_audit_event WHERE tenant_id = ? "
                + "AND event_id = ?", String.class, "phase7-oceanbase", keyRotationEvent)).isEqualTo("KEY_ROTATION");
        assertApplicationCannotMutate(() -> appJdbc.update("UPDATE device_event_inbox SET payload_json = '{}' "
                + "WHERE tenant_id = ? AND terminal_id = ? AND message_id = ?",
                "phase7-oceanbase", "controller-1", inboxMessage));
        assertThatThrownBy(() -> jdbc.update("UPDATE device_event_inbox SET payload_json = '{}' "
                + "WHERE tenant_id = ? AND terminal_id = ? AND message_id = ?",
                "phase7-oceanbase", "controller-1", inboxMessage)).hasMessageContaining("append-only");
        assertApplicationCannotMutate(() -> appJdbc.update("DELETE FROM access_security_audit_event WHERE tenant_id = ? "
                + "AND event_id = ?", "phase7-oceanbase", auditEvent));
        assertThatThrownBy(() -> jdbc.update("DELETE FROM access_security_audit_event WHERE tenant_id = ? "
                + "AND event_id = ?", "phase7-oceanbase", auditEvent)).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("UPDATE access_door_policy_audit_event SET event_payload = '{}' "
                + "WHERE event_id = ?", policyAuditEvent)).hasMessageContaining("append-only");

        appJdbc.update("INSERT INTO access_audit_retention_policy (policy_id, policy_version, online_retention_days, "
                        + "archive_retention_days, archive_mode, event_categories_json, evidence_reference, "
                        + "effective_at) VALUES ('PHASE7_DEV_ACCOUNTING_CYCLE', 1, 1825, 3650, "
                        + "'APPEND_ONLY_TABLE', ?, 'phase7-development-retention-v1', ?)",
                "[\"REVOCATION\",\"FIRE_RELEASE\",\"SNAPSHOT_EXPIRY\",\"CONSUMPTION_FREEZE\",\"PASSAGE_DECISION\"]",
                Timestamp.from(now));
        assertThat(appJdbc.queryForObject("SELECT online_retention_days + archive_retention_days "
                + "FROM access_audit_retention_policy WHERE policy_id = 'PHASE7_DEV_ACCOUNTING_CYCLE'",
                Integer.class)).isEqualTo(5475);
        assertApplicationCannotMutate(() -> appJdbc.update("UPDATE access_audit_retention_policy "
                + "SET archive_retention_days = 1 WHERE policy_id = 'PHASE7_DEV_ACCOUNTING_CYCLE' "
                + "AND policy_version = 1"));
        assertThatThrownBy(() -> jdbc.update("UPDATE access_audit_retention_policy "
                + "SET archive_retention_days = 1 WHERE policy_id = 'PHASE7_DEV_ACCOUNTING_CYCLE' "
                + "AND policy_version = 1")).hasMessageContaining("append-only");
        assertApplicationCannotMutate(() -> appJdbc.update("DELETE FROM access_snapshot_delivery_audit WHERE event_id = ?",
                snapshotAuditId));

        appJdbc.update("INSERT INTO access_snapshot_refresh_scope (tenant_id, scope_ref, requested_revision, "
                        + "processed_revision) VALUES (?, ?, 1, 0)",
                "phase7-oceanbase", "north-zone");
        assertThat(appJdbc.queryForObject("SELECT requested_revision FROM access_snapshot_refresh_scope "
                + "WHERE tenant_id = ? AND scope_ref = ?", Long.class,
                "phase7-oceanbase", "north-zone")).isEqualTo(1L);
    }

    private static void installAppendOnlyTriggers(JdbcTemplate jdbc) {
        createTriggers(jdbc, "access_security_audit_event");
        createTriggers(jdbc, "access_door_policy_audit_event");
        createTriggers(jdbc, "device_event_inbox");
        createTriggers(jdbc, "access_snapshot_delivery_audit");
        createTriggers(jdbc, "access_audit_retention_policy");
    }

    private static void createTriggers(JdbcTemplate jdbc, String tableName) {
        String updateTrigger = "trg_phase7_" + tableName + "_no_update";
        String deleteTrigger = "trg_phase7_" + tableName + "_no_delete";
        jdbc.execute("DROP TRIGGER IF EXISTS " + updateTrigger);
        jdbc.execute("DROP TRIGGER IF EXISTS " + deleteTrigger);
        jdbc.execute("CREATE TRIGGER " + updateTrigger + " BEFORE UPDATE ON " + tableName
                + " FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'append-only audit table'");
        jdbc.execute("CREATE TRIGGER " + deleteTrigger + " BEFORE DELETE ON " + tableName
                + " FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'append-only audit table'");
    }

    private static void assertApplicationCannotMutate(org.assertj.core.api.ThrowableAssert.ThrowingCallable mutation) {
        assertThatThrownBy(mutation).satisfies(exception -> {
            Throwable cause = exception;
            while (cause.getCause() != null) cause = cause.getCause();
            assertThat(cause.getMessage()).containsIgnoringCase("denied");
        });
    }
}
