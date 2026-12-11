package com.onecard.access.service;

import com.onecard.access.api.dto.PersonnelAccessAssignmentDTO;
import com.onecard.access.api.dto.PersonnelAccessSyncBatchDTO;
import com.onecard.access.api.dto.PersonnelAccessSyncDTO;
import com.onecard.access.api.dto.PersonnelEmploymentStatus;
import com.onecard.access.api.dto.PersonnelMasterEventDTO;
import com.onecard.access.mapper.AccessPermissionMapper;
import com.onecard.access.mapper.AccessCredentialSnapshotMapper;
import com.onecard.access.mapper.AccessDoorPolicyMapper;
import com.onecard.access.mapper.AccessSnapshotRefreshMapper;
import com.onecard.access.mapper.PersonnelAccessEventMapper;
import com.onecard.access.mapper.AccessSecurityAuditEventMapper;
import com.onecard.access.mapper.PersonnelCredentialReferenceMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PersonnelAccessIngestionServiceTest {

    private static SingleConnectionDataSource dataSource;
    private static PersonnelAccessIngestionService service;
    private static JdbcTemplate jdbc;
    private static TransactionTemplate transactions;

    @BeforeAll
    static void migrateAndWireServices() {
        dataSource = new SingleConnectionDataSource(
                "jdbc:h2:mem:access_personnel_ingestion;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(dataSource);
        transactions = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        var clock = java.time.Clock.fixed(Instant.parse("2026-12-10T12:00:00Z"), java.time.ZoneOffset.UTC);
        var permissionMapper = new AccessPermissionMapper(jdbc);
        var securityAuditService = new AccessSecurityAuditEventService(new AccessSecurityAuditEventMapper(jdbc));
        var refreshMapper = new AccessSnapshotRefreshMapper(jdbc);
            var jsonMapper = JsonMapper.builder().build();
            var signingProvider = new AccessSnapshotSigningKeyProvider(new com.onecard.access.config.AccessSnapshotSigningProperties(
                    "phase7-personnel-test-key", "Ed25519", null, null, null, true));
            var credentialSnapshotService = new AccessCredentialSnapshotService(
                    new AccessCredentialSnapshotMapper(jdbc), refreshMapper, new AccessSnapshotCryptography(jsonMapper),
                    jsonMapper, jakarta.validation.Validation.buildDefaultValidatorFactory().getValidator(), clock);
            var doorPolicyMapper = new AccessDoorPolicyMapper(jdbc, jsonMapper);
            var credentialReferenceMapper = new PersonnelCredentialReferenceMapper(jdbc);
        var permissionSync = new AccessPermissionSyncService(permissionMapper, securityAuditService, refreshMapper,
                    jsonMapper, clock);
        service = new PersonnelAccessIngestionService(new PersonnelAccessEventMapper(jdbc), permissionMapper,
                    refreshMapper, doorPolicyMapper, credentialReferenceMapper, credentialSnapshotService,
                    signingProvider, securityAuditService, new PersonnelAccessMappingService(), permissionSync,
                    jsonMapper, clock);
    }

    @AfterAll
    static void closeDataSource() {
        dataSource.destroy();
    }

    @BeforeEach
    void clearIngestionState() {
        jdbc.update("DELETE FROM access_personnel_event_inbox");
        jdbc.update("DELETE FROM access_personnel_event_cursor");
        jdbc.update("DELETE FROM access_personnel_credential_ref");
        jdbc.update("DELETE FROM access_snapshot_refresh_scope");
        jdbc.update("DELETE FROM access_security_audit_event");
        jdbc.update("DELETE FROM access_permission");
    }

    @Test
    void appliesDesiredAssignmentsRevokesRemovedPermissionsAndReplaysEventsIdempotently() {
        PersonnelAccessSyncDTO first = sync(event(1, PersonnelEmploymentStatus.ACTIVE),
                assignment("north-door", "north-zone"), assignment("cafeteria", "food-zone"));
        var applied = synchronize(batch(first));
        var replay = synchronize(batch(first));

        assertThat(applied.results().getFirst().status().name()).isEqualTo("APPLIED");
        assertThat(applied.results().getFirst().permissionChanges()).isEqualTo(2);
        assertThat(replay.results().getFirst().status().name()).isEqualTo("DUPLICATE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_permission WHERE tenant_id = 'school-a' "
                + "AND status = 'ACTIVE'", Integer.class)).isEqualTo(2);

        var changed = synchronize(batch(sync(event(2, PersonnelEmploymentStatus.ACTIVE),
                assignment("north-door", "north-zone"))));
        assertThat(changed.results().getFirst().permissionChanges()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_permission WHERE tenant_id = 'school-a' "
                + "AND status = 'ACTIVE'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_permission WHERE tenant_id = 'school-a' "
                + "AND permission_ref = 'cafeteria' AND status = 'REVOKED'", Integer.class)).isEqualTo(1);

        synchronize(batch(sync(event(3, PersonnelEmploymentStatus.TERMINATED))));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_permission WHERE tenant_id = 'school-a' "
                + "AND status = 'ACTIVE'", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT last_revision FROM access_personnel_event_cursor WHERE tenant_id = ? "
                + "AND person_id = ?", Long.class, "school-a", "person-00017")).isEqualTo(3L);
    }

    @Test
    void rejectsRevisionGapsAndRollsBackEveryEventInTheBatch() {
        PersonnelAccessSyncDTO initial = sync(event(1, PersonnelEmploymentStatus.ACTIVE),
                assignment("north-door", "north-zone"));
        synchronize(batch(initial));
        PersonnelAccessSyncDTO nextPerson = sync(eventFor("person-00018", 1, PersonnelEmploymentStatus.ACTIVE),
                assignment("storage", "storage-zone"));
        PersonnelAccessSyncDTO gap = sync(event(3, PersonnelEmploymentStatus.ACTIVE),
                assignment("cafeteria", "food-zone"));

        assertThatThrownBy(() -> synchronize(batch(nextPerson, gap)))
                .isInstanceOf(PersonnelAccessConflictException.class)
                .hasMessageContaining("gap");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_personnel_event_inbox", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_permission WHERE tenant_id = 'school-a' "
                + "AND status = 'ACTIVE'", Integer.class)).isEqualTo(1);
    }

    @Test
    void rejectsAnEventIdReusedWithChangedPayloadAndDoesNotPersistTheChange() {
        UUID eventId = UUID.randomUUID();
        PersonnelAccessSyncDTO original = sync(event(eventId, 1, PersonnelEmploymentStatus.ACTIVE),
                assignment("north-door", "north-zone"));
        synchronize(batch(original));
        PersonnelAccessSyncDTO changed = sync(event(eventId, 1, PersonnelEmploymentStatus.ACTIVE),
                assignment("cafeteria", "food-zone"));

        assertThatThrownBy(() -> synchronize(batch(changed)))
                .isInstanceOf(PersonnelAccessConflictException.class)
                .hasMessageContaining("different content");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_permission WHERE tenant_id = 'school-a' "
                + "AND status = 'ACTIVE'", Integer.class)).isEqualTo(1);
    }

    @Test
    void excludesUnconsumedPersonalFieldsFromTheStoredIdempotencyDigest() {
        UUID eventId = UUID.randomUUID();
        PersonnelAccessSyncDTO original = sync(event(eventId, 1, PersonnelEmploymentStatus.ACTIVE),
                assignment("north-door", "north-zone"));
        synchronize(batch(original));
        PersonnelMasterEventDTO changedPersonalFields = new PersonnelMasterEventDTO(eventId, 1, "person-00017",
                "Changed Synthetic Name", "DEPT-99", "VISITOR", PersonnelEmploymentStatus.ACTIVE,
                "different-document-ref", LocalDate.parse("2021-03-01"), null, "card-ref-ignored");

        var replay = synchronize(batch(sync(changedPersonalFields, assignment("north-door", "north-zone"))));

        assertThat(replay.results().getFirst().status().name()).isEqualTo("DUPLICATE");
        assertThat(jdbc.queryForObject("SELECT payload_digest FROM access_personnel_event_inbox "
                + "WHERE tenant_id = ? AND event_id = ?", String.class, "school-a", eventId.toString()))
                .matches("^[a-f0-9]{64}$");
        assertThat(jdbc.queryForList("SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS "
                + "WHERE TABLE_NAME = 'ACCESS_PERSONNEL_EVENT_INBOX'", String.class))
                .doesNotContain("FULL_NAME", "DEPARTMENT_CODE", "DOCUMENT_REFERENCE", "CARD_CREDENTIAL_REF");
    }

    @Test
    void queuesRefreshForBothOldAndNewScopesWhenAnAssignmentMoves() {
        synchronize(batch(sync(event(1, PersonnelEmploymentStatus.ACTIVE),
                assignment("north-door", "north-zone"))));
        jdbc.update("DELETE FROM access_snapshot_refresh_scope WHERE tenant_id = 'school-a'");

        synchronize(batch(sync(event(2, PersonnelEmploymentStatus.ACTIVE),
                assignment("north-door", "south-zone"))));

        assertThat(jdbc.queryForList("SELECT scope_ref FROM access_snapshot_refresh_scope WHERE tenant_id = ? "
                + "ORDER BY scope_ref", String.class, "school-a")).containsExactly("north-zone", "south-zone");
    }

    private static PersonnelAccessSyncBatchDTO batch(PersonnelAccessSyncDTO... events) {
        return new PersonnelAccessSyncBatchDTO(List.of(events));
    }

    private static com.onecard.access.api.dto.PersonnelAccessSyncBatchVO synchronize(
            PersonnelAccessSyncBatchDTO batch) {
        return transactions.execute(status -> service.synchronize("school-a", batch));
    }

    private static PersonnelAccessSyncDTO sync(PersonnelMasterEventDTO event,
            PersonnelAccessAssignmentDTO... assignments) {
        return new PersonnelAccessSyncDTO(event, List.of(assignments));
    }

    private static PersonnelMasterEventDTO event(long revision, PersonnelEmploymentStatus status) {
        return eventFor("person-00017", revision, status);
    }

    private static PersonnelMasterEventDTO eventFor(String personId, long revision,
            PersonnelEmploymentStatus status) {
        return event(UUID.randomUUID(), personId, revision, status);
    }

    private static PersonnelMasterEventDTO event(UUID eventId, long revision, PersonnelEmploymentStatus status) {
        return event(eventId, "person-00017", revision, status);
    }

    private static PersonnelMasterEventDTO event(UUID eventId, String personId, long revision,
            PersonnelEmploymentStatus status) {
        return new PersonnelMasterEventDTO(eventId, revision, personId, "Synthetic Person", "DEPT-02", "FORMAL",
                status, "document-ref-ignored", LocalDate.parse("2021-03-01"), null, "card-ref-ignored");
    }

    private static PersonnelAccessAssignmentDTO assignment(String permissionRef, String scopeRef) {
        return new PersonnelAccessAssignmentDTO(permissionRef, scopeRef,
                Instant.parse("2026-12-10T00:00:00Z"), Instant.parse("2027-12-10T00:00:00Z"));
    }
}
