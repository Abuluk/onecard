package com.onecard.access.service;

import com.onecard.access.entity.DoorAsset;
import com.onecard.access.entity.DoorPolicy;
import com.onecard.access.entity.DoorType;
import com.onecard.access.dto.DoorAssetQuery;
import com.onecard.access.dto.DoorAssetStatus;
import com.onecard.access.mapper.AccessDoorPolicyMapper;
import com.onecard.device.api.dto.ControllerAccessCapabilityVO;
import com.onecard.device.api.dto.ControllerFireInterface;
import com.onecard.device.api.dto.ControllerPowerLossMode;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DoorPolicyServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-09T09:00:00Z");

    @Test
    void pagesAndFiltersDoorAssetsInTheDatabase() {
        TestContext context = context("door_asset_pagination");
        try {
            for (int number = 1; number <= 20; number++) {
                DoorAsset door = new DoorAsset("school-a", "door-" + String.format("%02d", number),
                        "controller-" + number, DoorType.EGRESS_ROUTE, "north-zone",
                        number == 20 ? DoorAsset.AssetStatus.RETIRED : DoorAsset.AssetStatus.DRAFT,
                        null, null, null, null, null, null, null, null, null);
                context.transactions().executeWithoutResult(transaction ->
                        context.service().saveDoorAsset(door, "security-admin"));
            }

            var firstPage = context.service().listAssets("school-a",
                    new DoorAssetQuery(null, null, null, 0, 12));
            var secondPage = context.service().listAssets("school-a",
                    new DoorAssetQuery(null, null, null, 1, 12));
            var filtered = context.service().listAssets("school-a",
                    new DoorAssetQuery("door-20", DoorAssetStatus.RETIRED, null, 0, 12));

            assertThat(firstPage.totalElements()).isEqualTo(20);
            assertThat(firstPage.items()).hasSize(12);
            assertThat(firstPage.items().getFirst().doorId()).isEqualTo("door-01");
            assertThat(secondPage.items()).hasSize(8);
            assertThat(filtered.totalElements()).isEqualTo(1);
            assertThat(filtered.items().getFirst().doorId()).isEqualTo("door-20");
            assertThat(filtered.items().getFirst().status()).isEqualTo(DoorAssetStatus.RETIRED);
        } finally {
            context.dataSource().destroy();
        }
    }

    @Test
    void retiringAnApprovedDoorRefreshesItsPreviousPermissionScope() {
        TestContext context = context("door_asset_retirement");
        try {
            context.transactions().executeWithoutResult(transaction ->
                    context.service().saveDoorAsset(approvedEgressAsset(), "security-admin"));
            DoorAsset retired = new DoorAsset("school-a", "door-1", "controller-1", DoorType.EGRESS_ROUTE,
                    "north-zone", DoorAsset.AssetStatus.RETIRED, DoorAsset.LockType.POWER_FAILS_OPEN,
                    DoorAsset.FireInterface.DRY_CONTACT, false, false, false, false, null, false,
                    "approved-door-asset-evidence", "controller-model", "firmware-v1", "HTTPS_JSON", "IP",
                    "OSDP", 150, 1000, 60L);

            context.transactions().executeWithoutResult(transaction ->
                    context.service().saveDoorAsset(retired, "security-admin"));

            assertThat(context.jdbc().queryForObject("SELECT asset_status FROM access_door_asset "
                    + "WHERE tenant_id = 'school-a' AND door_id = 'door-1'", String.class)).isEqualTo("RETIRED");
            assertThat(context.jdbc().queryForObject("SELECT requested_revision FROM access_snapshot_refresh_scope "
                    + "WHERE tenant_id = 'school-a' AND scope_ref = 'north-zone'", Long.class)).isEqualTo(2L);
        } finally {
            context.dataSource().destroy();
        }
    }

    @Test
    void persistsDoorAssetDraftAndPublishedPolicyWithAnOrderedAuditChain() throws Exception {
        TestContext context = context("door_policy_success");
        try {
            context.transactions().executeWithoutResult(transaction -> context.service().saveDoorAsset(
                    approvedEgressAsset(), "security-admin"));
            context.transactions().executeWithoutResult(transaction -> context.service().saveDoorAsset(
                    approvedEgressAsset(), "security-admin"));
            context.transactions().executeWithoutResult(transaction -> context.service().saveDoorAsset(
                    new DoorAsset("school-a", "door-1", "controller-1", DoorType.EGRESS_ROUTE, "north-zone",
                            DoorAsset.AssetStatus.APPROVED, DoorAsset.LockType.POWER_FAILS_OPEN,
                            DoorAsset.FireInterface.DRY_CONTACT, false, true, false, false, null, false,
                            "approved-door-asset-evidence", "controller-model", "firmware-v1", "HTTPS_JSON", "IP",
                            "OSDP", 150, 1000, 60L), "security-admin"));
            DoorPolicy draft = context.transactions().execute(transaction -> context.service().saveDraft(
                    egressDraft(), "policy-draft-success", "security-admin"));

            DoorPolicy published = context.transactions().execute(transaction -> context.service().publish("school-a",
                    DoorType.EGRESS_ROUTE, "north-zone", draft.policyVersion(), "security-admin"));
            context.transactions().executeWithoutResult(transaction -> context.service().revoke("school-a",
                    DoorType.EGRESS_ROUTE, "north-zone", draft.policyVersion(), "security-admin"));

            assertThat(published.status()).isEqualTo(DoorPolicy.PolicyStatus.PUBLISHED);
            assertThat(context.jdbc().queryForObject("SELECT controller_model FROM access_door_asset "
                    + "WHERE tenant_id = 'school-a' AND door_id = 'door-1'", String.class))
                    .isEqualTo("controller-model");
            assertThat(context.jdbc().queryForObject("SELECT offline_event_capacity FROM access_door_asset "
                    + "WHERE tenant_id = 'school-a' AND door_id = 'door-1'", Integer.class)).isEqualTo(1000);
            assertThat(context.jdbc().queryForObject("SELECT policy_status FROM access_door_policy "
                    + "WHERE tenant_id = 'school-a' AND door_type = 'EGRESS_ROUTE' AND security_zone = 'north-zone'",
                    String.class)).isEqualTo("REVOKED");
            assertAuditHashChain(context.jdbc(), 5);
            assertThat(context.jdbc().queryForList("SELECT event_type FROM access_door_policy_audit_event "
                    + "WHERE tenant_id = 'school-a' ORDER BY event_sequence", String.class))
                    .containsExactly("DOOR_ASSET_REGISTERED", "DOOR_ASSET_UPDATED", "POLICY_CREATED",
                            "POLICY_PUBLISHED", "POLICY_REVOKED");
            var auditPage = context.service().listPolicyAuditEvents("school-a", 0, 2);
            assertThat(auditPage.totalElements()).isEqualTo(5);
            assertThat(auditPage.items()).extracting(record -> record.eventType())
                    .containsExactly("POLICY_REVOKED", "POLICY_PUBLISHED");
            assertThat(auditPage.items().getFirst().eventHash()).isNotBlank();
            assertThat(auditPage.items().getFirst().eventPayload()).contains("policyVersion");
        } finally {
            context.dataSource().destroy();
        }
    }

    @Test
    void coalescesTwentyPolicyPublicationsIntoOneScopeRefreshRequest() {
        TestContext context = context("door_policy_change_storm");
        try {
            context.transactions().executeWithoutResult(transaction -> context.service().saveDoorAsset(
                    approvedEgressAsset(), "security-admin"));
            for (int change = 1; change <= 20; change++) {
                String idempotencyKey = "policy-storm-" + change;
                DoorPolicy draft = context.transactions().execute(transaction -> context.service().saveDraft(
                        egressDraft(), idempotencyKey, "security-admin"));
                context.transactions().executeWithoutResult(transaction -> context.service().publish("school-a",
                        DoorType.EGRESS_ROUTE, "north-zone", draft.policyVersion(), "security-admin"));
            }

            assertThat(context.jdbc().queryForObject("SELECT COUNT(*) FROM access_snapshot_refresh_scope "
                    + "WHERE tenant_id = 'school-a' AND scope_ref = 'north-zone'", Integer.class)).isEqualTo(1);
            assertThat(context.jdbc().queryForObject("SELECT requested_revision FROM access_snapshot_refresh_scope "
                    + "WHERE tenant_id = 'school-a' AND scope_ref = 'north-zone'", Long.class)).isEqualTo(21L);
            assertThat(context.jdbc().queryForObject("SELECT COUNT(*) FROM access_door_policy_audit_event "
                    + "WHERE tenant_id = 'school-a' AND event_type = 'POLICY_PUBLISHED'", Integer.class))
                    .isEqualTo(20);
        } finally {
            context.dataSource().destroy();
        }
    }

    @Test
    void failedCapabilityValidationLeavesPolicyDraftAndDoesNotAppendPublicationAudit() throws Exception {
        TestContext context = context("door_policy_rejected", pendingCapability());
        try {
            context.transactions().executeWithoutResult(transaction -> context.service().saveDoorAsset(
                    approvedEgressAsset(), "security-admin"));
            DoorPolicy draft = context.transactions().execute(transaction -> context.service().saveDraft(
                    egressDraft(), "policy-draft-rejected", "security-admin"));

            assertThatThrownBy(() -> context.transactions().execute(transaction -> context.service().publish(
                    "school-a", DoorType.EGRESS_ROUTE, "north-zone", draft.policyVersion(),
                    "security-admin")))
                    .isInstanceOf(DoorPolicyService.DoorPolicyPublicationException.class);

            assertThat(context.jdbc().queryForObject("SELECT policy_status FROM access_door_policy "
                    + "WHERE tenant_id = 'school-a' AND door_type = 'EGRESS_ROUTE' AND security_zone = 'north-zone'",
                    String.class)).isEqualTo("DRAFT");
            assertThat(context.jdbc().queryForObject("SELECT COUNT(*) FROM access_door_policy_audit_event "
                    + "WHERE tenant_id = 'school-a' AND event_type = 'POLICY_PUBLISHED'", Integer.class)).isZero();
            assertAuditHashChain(context.jdbc(), 2);
        } finally {
            context.dataSource().destroy();
        }
    }

    @Test
    void storesAnIncompleteDraftWithoutInventingFireApprovalOrHardwareValues() throws Exception {
        TestContext context = context("door_policy_incomplete_draft");
        try {
            context.transactions().executeWithoutResult(transaction -> context.service().saveDoorAsset(
                    new DoorAsset("school-a", "door-unknown", null, DoorType.STORAGE, "storage-zone",
                            DoorAsset.AssetStatus.PENDING_HARDWARE_SELECTION, null, null, null, null, null, null,
                            null, null, null), "security-admin"));
            DoorPolicy draft = context.transactions().execute(transaction -> context.service().saveDraft(
                    new DoorPolicy("school-a", DoorType.STORAGE, "storage-zone", 0,
                            DoorPolicy.PolicyStatus.DRAFT, null, null, null, null), "policy-draft-incomplete",
                    "security-admin"));

            assertThat(draft.policyVersion()).isEqualTo(1);
            assertThat(context.jdbc().queryForObject("SELECT fire_review_approved FROM access_door_policy "
                    + "WHERE tenant_id = 'school-a' AND door_type = 'STORAGE' AND security_zone = 'storage-zone'",
                    Boolean.class)).isNull();
            assertThat(context.jdbc().queryForObject("SELECT lock_type FROM access_door_asset "
                    + "WHERE tenant_id = 'school-a' AND door_id = 'door-unknown'", String.class)).isNull();

            assertThatThrownBy(() -> context.transactions().execute(transaction -> context.service().publish(
                    "school-a", DoorType.STORAGE, "storage-zone", draft.policyVersion(), "security-admin")))
                    .isInstanceOf(DoorPolicyService.DoorPolicyPublicationException.class);
        } finally {
            context.dataSource().destroy();
        }
    }

    @Test
    void replaysTheSameDraftForAnIdenticalIdempotencyKeyAndRejectsChangedContent() throws Exception {
        TestContext context = context("door_policy_idempotency");
        try {
            DoorPolicy first = context.transactions().execute(transaction -> context.service().saveDraft(
                    egressDraft(), "draft-idempotency-001", "security-admin"));
            DoorPolicy replay = context.transactions().execute(transaction -> context.service().saveDraft(
                    egressDraft(), "draft-idempotency-001", "security-admin"));

            assertThat(replay.policyVersion()).isEqualTo(first.policyVersion());
            assertThat(context.jdbc().queryForObject("SELECT COUNT(*) FROM access_door_policy", Integer.class))
                    .isEqualTo(1);
            assertThat(context.jdbc().queryForObject("SELECT COUNT(*) FROM access_door_policy_audit_event "
                    + "WHERE event_type = 'POLICY_CREATED'", Integer.class)).isEqualTo(1);

            DoorPolicy changed = new DoorPolicy("school-a", DoorType.EGRESS_ROUTE, "north-zone", 0,
                    DoorPolicy.PolicyStatus.DRAFT, null, null, null, null);
            assertThatThrownBy(() -> context.transactions().execute(transaction -> context.service().saveDraft(
                    changed, "draft-idempotency-001", "security-admin")))
                    .isInstanceOf(DoorPolicyService.IdempotencyConflictException.class);
            assertThat(context.jdbc().queryForObject("SELECT COUNT(*) FROM access_door_policy", Integer.class))
                    .isEqualTo(1);
        } finally {
            context.dataSource().destroy();
        }
    }

    private static TestContext context(String databaseName) {
        return context(databaseName, verifiedCapability());
    }

    private static TestContext context(String databaseName, ControllerAccessCapabilityVO capability) {
        SingleConnectionDataSource dataSource = new SingleConnectionDataSource(
                "jdbc:h2:mem:" + databaseName + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
        int migrations = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                .load().migrate().migrationsExecuted;
        assertThat(migrations).isEqualTo(21);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        AccessDoorPolicyMapper mapper = new AccessDoorPolicyMapper(jdbc, JsonMapper.builder().build());
        ControllerCapabilityProvider capabilityProvider = (tenantId, deviceId) ->
                "school-a".equals(tenantId) && "controller-1".equals(deviceId)
                        ? java.util.Optional.of(capability) : java.util.Optional.empty();
        DoorPolicyService service = new DoorPolicyService(mapper, new com.onecard.access.mapper.AccessSnapshotRefreshMapper(jdbc),
                new DoorPolicyPublicationValidator(), capabilityProvider, JsonMapper.builder().build(),
                Clock.fixed(NOW, ZoneOffset.UTC));
        return new TestContext(dataSource, jdbc, service,
                new TransactionTemplate(new DataSourceTransactionManager(dataSource)));
    }

    private static DoorAsset approvedEgressAsset() {
        return new DoorAsset("school-a", "door-1", "controller-1", DoorType.EGRESS_ROUTE, "north-zone",
                DoorAsset.AssetStatus.APPROVED, DoorAsset.LockType.POWER_FAILS_OPEN,
                DoorAsset.FireInterface.DRY_CONTACT, false, false, false, false, null, false,
                "approved-door-asset-evidence", "controller-model", "firmware-v1", "HTTPS_JSON", "IP",
                "OSDP", 150, 1000, 60L);
    }

    private static DoorPolicy egressDraft() {
        return new DoorPolicy("school-a", DoorType.EGRESS_ROUTE, "north-zone", 0,
                DoorPolicy.PolicyStatus.DRAFT,
                new DoorPolicy.FireReview(DoorPolicy.FireAction.RELEASE, DoorPolicy.PowerLossBehavior.FAIL_OPEN,
                        true, "fire-review-evidence"),
                new DoorPolicy.OfflineSettings(DoorPolicy.NetworkMode.ONLINE_ONLY, null, null, 60L, null, 0,
                        null, null, List.of(), true, null),
                new DoorPolicy.SnapshotTtls(60L, 60L, 60L),
                new DoorPolicy.CapacityPlan(100, new BigDecimal("1.2")));
    }

    private static ControllerAccessCapabilityVO verifiedCapability() {
        return new ControllerAccessCapabilityVO("school-a", "controller-1", "controller-model", "firmware-v1",
                "HTTPS_JSON", "IP", "OSDP", 150, 1000, 3600L,
                EnumSet.of(ControllerPowerLossMode.POWER_FAILS_OPEN),
                EnumSet.of(ControllerFireInterface.DRY_CONTACT), null, "TLS_AES_256_GCM_SHA384", "AES-128",
                "controller-capability-evidence", "approved-security-profile", true, true, true, true, true, true,
                false, true);
    }

    private static ControllerAccessCapabilityVO pendingCapability() {
        return new ControllerAccessCapabilityVO("school-a", "controller-1", null, null, null, null, null,
                null, null, null, EnumSet.noneOf(ControllerPowerLossMode.class),
                EnumSet.noneOf(ControllerFireInterface.class), null, null, null, null, null,
                false, false, false, false, false, false, false, false);
    }

    private static void assertAuditHashChain(JdbcTemplate jdbc, int expectedEvents) {
        List<AuditEntry> entries = jdbc.query("SELECT tenant_id, door_type, security_zone, event_sequence, "
                        + "policy_version, event_type, actor_id, occurred_at, payload_hash, previous_hash, "
                        + "event_hash, event_payload "
                        + "FROM access_door_policy_audit_event WHERE tenant_id = 'school-a' "
                        + "AND door_type = 'EGRESS_ROUTE' AND security_zone = 'north-zone' ORDER BY event_sequence",
                (resultSet, rowNumber) -> new AuditEntry(resultSet.getString("tenant_id"),
                        resultSet.getString("door_type"), resultSet.getString("security_zone"),
                        resultSet.getLong("event_sequence"), resultSet.getLong("policy_version"),
                        resultSet.getString("event_type"), resultSet.getString("actor_id"),
                        resultSet.getTimestamp("occurred_at").toInstant(),
                        resultSet.getString("payload_hash"), resultSet.getString("previous_hash"),
                        resultSet.getString("event_hash"), resultSet.getString("event_payload")));
        assertThat(entries).hasSize(expectedEvents);
        assertThat(entries.getFirst().previousHash()).isNull();
        for (int index = 0; index < entries.size(); index++) {
            AuditEntry entry = entries.get(index);
            assertThat(entry.sequence()).isEqualTo(index + 1L);
            assertThat(entry.payloadHash()).isEqualTo(sha256(entry.eventPayload()));
            assertThat(entry.eventHash()).isEqualTo(sha256("door-policy-audit-v1\n" + entry.tenantId() + "\n"
                    + entry.doorType() + "\n" + entry.securityZone() + "\n" + entry.sequence() + "\n"
                    + entry.policyVersion() + "\n" + entry.eventType() + "\n" + entry.actorId() + "\n"
                    + entry.occurredAt() + "\n" + entry.payloadHash() + "\n"
                    + java.util.Objects.toString(entry.previousHash(), "")));
            if (index > 0) {
                assertThat(entry.previousHash()).isEqualTo(entries.get(index - 1).eventHash());
            }
        }
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private record AuditEntry(String tenantId, String doorType, String securityZone, long sequence,
            long policyVersion, String eventType, String actorId, Instant occurredAt, String payloadHash,
            String previousHash, String eventHash, String eventPayload) {
    }

    private record TestContext(SingleConnectionDataSource dataSource, JdbcTemplate jdbc, DoorPolicyService service,
            TransactionTemplate transactions) {
    }
}
