package com.onecard.access.service;

import com.onecard.access.config.AccessSnapshotSigningProperties;
import com.onecard.access.api.dto.AccessCredentialSnapshotEntryDTO;
import com.onecard.access.api.dto.AccessPermissionDTO;
import com.onecard.access.api.dto.AccessPermissionStatus;
import com.onecard.access.entity.AccessSnapshotDeliveryStatus;
import com.onecard.access.entity.DoorAsset;
import com.onecard.access.entity.DoorPolicy;
import com.onecard.access.entity.DoorType;
import com.onecard.access.mapper.AccessDoorPolicyMapper;
import com.onecard.access.mapper.AccessPermissionMapper;
import com.onecard.access.mapper.AccessSnapshotDeliveryMapper;
import com.onecard.access.mapper.AccessSnapshotRefreshMapper;
import com.onecard.access.mapper.AccessSnapshotMapper;
import com.onecard.access.mapper.AccessCredentialSnapshotMapper;
import com.onecard.common.result.Result;
import com.onecard.device.api.DeviceAccessSnapshotApi;
import com.onecard.device.api.dto.AccessSnapshotCommandCreateDTO;
import com.onecard.device.api.dto.AccessSnapshotCommandVO;
import com.onecard.device.api.dto.DeviceCommandAckResult;
import com.onecard.device.api.dto.DeviceCommandStatus;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentCaptor.forClass;

class AccessSnapshotDeliveryWorkflowTest {

    @Test
    void createsOneSignedSnapshotAndAuditsItsMatchingDeviceApplication() {
        try (Workflow workflow = Workflow.open("access_snapshot_delivery_success")) {
            workflow.seedDoor("door-1");
            var queued = workflow.inTransaction(() -> workflow.deliveryService.queueForDoor("school-a", "door-1",
                    "phase7-snapshot-success", "test-operator"));
            var duplicate = workflow.inTransaction(() -> workflow.deliveryService.queueForDoor("school-a", "door-1",
                    "phase7-snapshot-success", "test-operator"));

            assertThat(duplicate.deliveryId()).isEqualTo(queued.deliveryId());
            assertThat(workflow.jdbc.queryForObject("SELECT COUNT(*) FROM access_policy_snapshot", Integer.class))
                    .isEqualTo(1);

            UUID commandId = UUID.randomUUID();
            AccessSnapshotCommandVO pending = workflow.command(queued, commandId, DeviceCommandStatus.PENDING,
                    null, null);
            when(workflow.deviceApi.createAccessSnapshotCommand(eq("school-a"), eq("controller-1"),
                    eq("access-snapshot-" + queued.snapshotId()), any(AccessSnapshotCommandCreateDTO.class)))
                    .thenReturn(Result.success(pending));
            when(workflow.deviceApi.getAccessSnapshotCommand("school-a", "controller-1", commandId))
                    .thenReturn(Result.success(pending));

            workflow.coordinator.processBatch(10);
            assertThat(workflow.deliveryMapper.findById("school-a", queued.deliveryId()).status())
                    .isEqualTo(AccessSnapshotDeliveryStatus.SUBMITTED);

            ObjectNode acknowledgement = workflow.jsonMapper.createObjectNode();
            acknowledgement.put("snapshotVersion", queued.snapshotVersion());
            acknowledgement.put("snapshotDigest", queued.snapshotDigest());
            AccessSnapshotCommandVO applied = workflow.command(queued, commandId, DeviceCommandStatus.ACKNOWLEDGED,
                    DeviceCommandAckResult.APPLIED, acknowledgement);
            when(workflow.deviceApi.getAccessSnapshotCommand("school-a", "controller-1", commandId))
                    .thenReturn(Result.success(applied));

            workflow.coordinator.processBatch(10);

            assertThat(workflow.deliveryMapper.findById("school-a", queued.deliveryId()).status())
                    .isEqualTo(AccessSnapshotDeliveryStatus.APPLIED);
            var verification = workflow.auditVerifier.verify("school-a", "door-1");
            assertThat(verification.valid()).isTrue();
            assertThat(verification.eventCount()).isEqualTo(4);
            verify(workflow.deviceApi).createAccessSnapshotCommand(eq("school-a"), eq("controller-1"),
                    eq("access-snapshot-" + queued.snapshotId()), any(AccessSnapshotCommandCreateDTO.class));

            workflow.jdbc.update("UPDATE access_snapshot_delivery_audit SET event_payload_json = '{}' "
                    + "WHERE tenant_id = 'school-a' AND door_id = 'door-1' AND event_sequence = 1");
            assertThat(workflow.auditVerifier.verify("school-a", "door-1").valid()).isFalse();
        }
    }

    @Test
    void sendsTheLatestCredentialSnapshotWithIndependentAcknowledgementFields() throws Exception {
        try (Workflow workflow = Workflow.open("access_credential_snapshot_delivery")) {
            workflow.seedDoor("door-credential");
            var signingKey = workflow.signingProvider.currentKey();
            Instant validFrom = Instant.now().minusSeconds(5);
            workflow.inTransaction(() -> workflow.credentialSnapshotService.createAndStore("school-a", "north-zone",
                    List.of(new AccessCredentialSnapshotEntryDTO("temporary-code", "person-1", "TEMPORARY_CODE",
                            true, true, true, validFrom, validFrom.plusSeconds(50), null, null)),
                    Duration.ofSeconds(50), signingKey.keyId(), signingKey.algorithm(), signingKey.privateKey()));

            UUID commandId = UUID.randomUUID();
            when(workflow.deviceApi.createAccessSnapshotCommand(eq("school-a"), eq("controller-1"), any(), any()))
                    .thenAnswer(invocation -> {
                        AccessSnapshotCommandCreateDTO request = invocation.getArgument(3);
                        return Result.success(new AccessSnapshotCommandVO(commandId, "school-a", "controller-1", 1,
                                DeviceCommandStatus.PENDING, null, "c".repeat(64), null, null, 0,
                                request.expiresAt(), Instant.now()));
                    });
            when(workflow.deviceApi.getAccessSnapshotCommand("school-a", "controller-1", commandId))
                    .thenReturn(Result.success(new AccessSnapshotCommandVO(commandId, "school-a", "controller-1", 1,
                            DeviceCommandStatus.PENDING, null, "c".repeat(64), null, null, 0,
                            Instant.now().plusSeconds(60), Instant.now())));

            workflow.coordinator.processBatch(10);

            var delivery = workflow.jdbc.queryForObject("SELECT signed_snapshot_json FROM access_snapshot_delivery "
                    + "WHERE door_id = 'door-credential'", String.class);
            var bundle = workflow.jsonMapper.readTree(delivery);
            assertThat(bundle.path("signedCredentialSnapshot").path("payload").path("version").longValue()).isEqualTo(1);
            var requestCaptor = forClass(AccessSnapshotCommandCreateDTO.class);
            verify(workflow.deviceApi).createAccessSnapshotCommand(eq("school-a"), eq("controller-1"), any(),
                    requestCaptor.capture());
            assertThat(requestCaptor.getValue().signedCredentialSnapshot()).isNotNull();

            ObjectNode acknowledgement = workflow.jsonMapper.createObjectNode();
            acknowledgement.put("snapshotVersion", bundle.path("signedSnapshot").path("payload")
                    .path("version").longValue());
            acknowledgement.put("snapshotDigest", bundle.path("signedSnapshot").path("contentDigest").asText());
            acknowledgement.put("credentialSnapshotVersion", bundle.path("signedCredentialSnapshot")
                    .path("payload").path("version").longValue());
            acknowledgement.put("credentialSnapshotDigest", bundle.path("signedCredentialSnapshot")
                    .path("contentDigest").asText());
            var queued = workflow.deliveryMapper.findById("school-a", UUID.fromString(
                    workflow.jdbc.queryForObject("SELECT delivery_id FROM access_snapshot_delivery "
                            + "WHERE door_id = 'door-credential'", String.class)));
            when(workflow.deviceApi.getAccessSnapshotCommand("school-a", "controller-1", commandId))
                    .thenReturn(Result.success(workflow.command(queued, commandId, DeviceCommandStatus.ACKNOWLEDGED,
                            DeviceCommandAckResult.APPLIED, acknowledgement)));

            workflow.coordinator.processBatch(10);

            assertThat(workflow.deliveryMapper.findById("school-a", queued.deliveryId()).status())
                    .isEqualTo(AccessSnapshotDeliveryStatus.APPLIED);
        }
    }

    @Test
    void rejectsAnAppliedAcknowledgementWithAMismatchedSnapshotDigest() {
        try (Workflow workflow = Workflow.open("access_snapshot_delivery_mismatch")) {
            workflow.seedDoor("door-2");
            var queued = workflow.inTransaction(() -> workflow.deliveryService.queueForDoor("school-a", "door-2",
                    "phase7-snapshot-mismatch", "test-operator"));
            UUID commandId = UUID.randomUUID();
            AccessSnapshotCommandVO pending = workflow.command(queued, commandId, DeviceCommandStatus.PENDING,
                    null, null);
            when(workflow.deviceApi.createAccessSnapshotCommand(eq("school-a"), eq("controller-1"), any(), any()))
                    .thenReturn(Result.success(pending));
            when(workflow.deviceApi.getAccessSnapshotCommand("school-a", "controller-1", commandId))
                    .thenReturn(Result.success(pending));
            workflow.coordinator.processBatch(10);

            ObjectNode acknowledgement = workflow.jsonMapper.createObjectNode();
            acknowledgement.put("snapshotVersion", queued.snapshotVersion());
            acknowledgement.put("snapshotDigest", "f".repeat(64));
            AccessSnapshotCommandVO applied = workflow.command(queued, commandId, DeviceCommandStatus.ACKNOWLEDGED,
                    DeviceCommandAckResult.APPLIED, acknowledgement);
            when(workflow.deviceApi.getAccessSnapshotCommand("school-a", "controller-1", commandId))
                    .thenReturn(Result.success(applied));
            workflow.coordinator.processBatch(10);

            assertThat(workflow.deliveryMapper.findById("school-a", queued.deliveryId()).status())
                    .isEqualTo(AccessSnapshotDeliveryStatus.REJECTED);
            assertThat(workflow.auditVerifier.verify("school-a", "door-2").valid()).isTrue();
        }
    }

    @Test
    void permissionRefreshOutboxQueuesNewSnapshotsForApprovedDoors() {
        try (Workflow workflow = Workflow.open("access_snapshot_refresh_workflow")) {
            workflow.seedDoor("door-refresh");
            workflow.inTransaction(() -> {
                workflow.refreshMapper.requestRefresh("school-a", "north-zone", Instant.now());
                return null;
            });
            UUID commandId = UUID.randomUUID();
            when(workflow.deviceApi.createAccessSnapshotCommand(eq("school-a"), eq("controller-1"), any(),
                    any(AccessSnapshotCommandCreateDTO.class))).thenAnswer(invocation -> {
                        AccessSnapshotCommandCreateDTO request = invocation.getArgument(3);
                        return Result.success(new AccessSnapshotCommandVO(commandId, "school-a", "controller-1", 1,
                                DeviceCommandStatus.PENDING, null, "c".repeat(64), null, null, 0,
                                request.expiresAt(), Instant.now()));
                    });
            when(workflow.deviceApi.getAccessSnapshotCommand("school-a", "controller-1", commandId))
                    .thenReturn(Result.success(new AccessSnapshotCommandVO(commandId, "school-a", "controller-1", 1,
                            DeviceCommandStatus.PENDING, null, "c".repeat(64), null, null, 0,
                            Instant.now().plusSeconds(60), Instant.now())));

            workflow.coordinator.processBatch(10);

            assertThat(workflow.jdbc.queryForObject("SELECT COUNT(*) FROM access_snapshot_delivery "
                    + "WHERE door_id = 'door-refresh' AND delivery_status = 'SUBMITTED'", Integer.class)).isEqualTo(1);
            assertThat(workflow.jdbc.queryForObject("SELECT processed_revision FROM access_snapshot_refresh_scope "
                    + "WHERE tenant_id = 'school-a' AND scope_ref = 'north-zone'", Long.class)).isEqualTo(1L);
        }
    }

    @Test
    void hrRevocationTriggersAFullSnapshotWithoutTheRevokedPersonAndQueuesItForTheController() {
        try (Workflow workflow = Workflow.open("access_snapshot_refresh_revocation")) {
            workflow.seedDoor("door-revocation");
            Instant validFrom = Instant.now().minusSeconds(60);
            Instant validUntil = Instant.now().plusSeconds(3600);
            AccessPermissionDTO active = new AccessPermissionDTO("school-a", "hr-master", "person-00017",
                    "north-egress", "north-zone", 1, validFrom, validUntil, AccessPermissionStatus.ACTIVE);
            AccessPermissionDTO revoked = new AccessPermissionDTO("school-a", "hr-master", "person-00017",
                    "north-egress", "north-zone", 2, validFrom, validUntil, AccessPermissionStatus.REVOKED);
            assertThat(workflow.permissionSyncService.synchronize(active))
                    .isEqualTo(AccessPermissionMapper.Decision.APPLIED);
            assertThat(workflow.permissionSyncService.synchronize(revoked))
                    .isEqualTo(AccessPermissionMapper.Decision.APPLIED);

            UUID commandId = UUID.randomUUID();
            when(workflow.deviceApi.createAccessSnapshotCommand(eq("school-a"), eq("controller-1"), any(),
                    any(AccessSnapshotCommandCreateDTO.class))).thenAnswer(invocation -> {
                        AccessSnapshotCommandCreateDTO request = invocation.getArgument(3);
                        return Result.success(new AccessSnapshotCommandVO(commandId, "school-a", "controller-1", 1,
                                DeviceCommandStatus.PENDING, null, "c".repeat(64), null, null, 0,
                                request.expiresAt(), Instant.now()));
                    });
            when(workflow.deviceApi.getAccessSnapshotCommand("school-a", "controller-1", commandId))
                    .thenReturn(Result.success(new AccessSnapshotCommandVO(commandId, "school-a", "controller-1", 1,
                            DeviceCommandStatus.PENDING, null, "c".repeat(64), null, null, 0,
                            Instant.now().plusSeconds(60), Instant.now())));

            workflow.coordinator.processBatch(10);

            String storedSnapshot = workflow.jdbc.queryForObject("SELECT payload_json FROM access_policy_snapshot "
                    + "ORDER BY version DESC LIMIT 1", String.class);
            assertThat(storedSnapshot).contains("\"grants\":[]");
            assertThat(storedSnapshot).doesNotContain("person-00017");
            assertThat(workflow.jdbc.queryForObject("SELECT COUNT(*) FROM access_snapshot_delivery "
                    + "WHERE door_id = 'door-revocation' AND delivery_status = 'SUBMITTED'", Integer.class)).isEqualTo(1);
            assertThat(workflow.jdbc.queryForObject("SELECT COUNT(*) FROM access_security_audit_event "
                    + "WHERE event_type = 'REVOCATION' AND subject_ref = 'person-00017'", Integer.class)).isEqualTo(1);
        }
    }

    private static final class Workflow implements AutoCloseable {

        private final SingleConnectionDataSource dataSource;
        private final JdbcTemplate jdbc;
        private final TransactionTemplate transactions;
        private final JsonMapper jsonMapper;
        private final DeviceAccessSnapshotApi deviceApi;
        private final AccessDoorPolicyMapper doorPolicyMapper;
        private final AccessSnapshotDeliveryMapper deliveryMapper;
        private final AccessSnapshotRefreshMapper refreshMapper;
        private final AccessCredentialSnapshotMapper credentialSnapshotMapper;
        private final AccessSnapshotSigningKeyProvider signingProvider;
        private final AccessCredentialSnapshotService credentialSnapshotService;
        private final AccessPermissionSyncService permissionSyncService;
        private final AccessSnapshotDeliveryService deliveryService;
        private final AccessSnapshotDeliveryCoordinator coordinator;
        private final AccessSnapshotDeliveryAuditVerifier auditVerifier;

        private Workflow(String databaseName) {
            dataSource = new SingleConnectionDataSource(
                    "jdbc:h2:mem:" + databaseName + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
            Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
            jdbc = new JdbcTemplate(dataSource);
            DataSourceTransactionManager transactionManager = new DataSourceTransactionManager(dataSource);
            transactions = new TransactionTemplate(transactionManager);
            jsonMapper = JsonMapper.builder().build();
            deviceApi = mock(DeviceAccessSnapshotApi.class);
            doorPolicyMapper = new AccessDoorPolicyMapper(jdbc, jsonMapper);
            deliveryMapper = new AccessSnapshotDeliveryMapper(jdbc);
            credentialSnapshotMapper = new AccessCredentialSnapshotMapper(jdbc);
            var auditMapper = new com.onecard.access.mapper.AccessSnapshotDeliveryAuditMapper(jdbc);
            var auditService = new AccessSnapshotDeliveryAuditService(auditMapper, jsonMapper);
            var securityAuditService = new AccessSecurityAuditEventService(
                    new com.onecard.access.mapper.AccessSecurityAuditEventMapper(jdbc));
            auditVerifier = new AccessSnapshotDeliveryAuditVerifier(auditMapper);
            Clock clock = Clock.systemUTC();
            var permissionMapper = new AccessPermissionMapper(jdbc);
            var snapshotMapper = new AccessSnapshotMapper(jdbc);
            var crypto = new AccessSnapshotCryptography(jsonMapper);
            var snapshotBuilder = new AccessSnapshotBuilder(permissionMapper, clock);
            var snapshotService = new AccessSnapshotService(snapshotMapper, snapshotBuilder, crypto, jsonMapper, clock);
            signingProvider = new AccessSnapshotSigningKeyProvider(new AccessSnapshotSigningProperties(
                    "phase7-test-key", "Ed25519", null, null, null, true));
            deliveryService = new AccessSnapshotDeliveryService(doorPolicyMapper, credentialSnapshotMapper,
                    deliveryMapper, auditService,
                    snapshotService, signingProvider, jsonMapper, clock);
            refreshMapper = new AccessSnapshotRefreshMapper(jdbc);
            credentialSnapshotService = new AccessCredentialSnapshotService(credentialSnapshotMapper, refreshMapper,
                    crypto, jsonMapper, jakarta.validation.Validation.buildDefaultValidatorFactory().getValidator(),
                    clock);
            permissionSyncService = new AccessPermissionSyncService(new AccessPermissionMapper(jdbc),
                    securityAuditService, refreshMapper, jsonMapper, clock);
            AccessSnapshotRefreshCoordinator refreshCoordinator = new AccessSnapshotRefreshCoordinator(refreshMapper,
                    doorPolicyMapper, deliveryService, clock, transactionManager);
            coordinator = new AccessSnapshotDeliveryCoordinator(deliveryMapper, refreshCoordinator, auditService,
                    deviceApi, jsonMapper, clock, transactionManager);
        }

        private static Workflow open(String databaseName) {
            return new Workflow(databaseName);
        }

        private <T> T inTransaction(java.util.function.Supplier<T> work) {
            return transactions.execute(status -> work.get());
        }

        private void seedDoor(String doorId) {
            Instant now = Instant.now();
            inTransaction(() -> {
                DoorAsset asset = new DoorAsset("school-a", doorId, "controller-1", DoorType.EGRESS_ROUTE,
                        "north-zone", DoorAsset.AssetStatus.APPROVED, DoorAsset.LockType.POWER_FAILS_OPEN,
                        DoorAsset.FireInterface.DRY_CONTACT, true, false, false, false, null, null,
                        "synthetic-fire-test", "dev-controller-v1", "1.2.3", "dev-access-v1", "TLS_TCP",
                        "OSDP_SC", 1200, 8000, 60L);
                doorPolicyMapper.saveAsset(asset, now);
                DoorPolicy policy = new DoorPolicy("school-a", DoorType.EGRESS_ROUTE, "north-zone", 1,
                        DoorPolicy.PolicyStatus.PUBLISHED,
                        new DoorPolicy.FireReview(DoorPolicy.FireAction.RELEASE,
                                DoorPolicy.PowerLossBehavior.FAIL_OPEN, true, "synthetic-fire-test"),
                        new DoorPolicy.OfflineSettings(DoorPolicy.NetworkMode.ONLINE_ONLY, null, null, 60L,
                                null, null, null, null, List.of(), true, null),
                        new DoorPolicy.SnapshotTtls(60L, 60L, 60L),
                        new DoorPolicy.CapacityPlan(100, new BigDecimal("1.2")));
                doorPolicyMapper.allocateNextPolicyVersion("school-a", DoorType.EGRESS_ROUTE, "north-zone", now);
                doorPolicyMapper.insertPolicy(policy, "[]", now);
                return null;
            });
        }

        private AccessSnapshotCommandVO command(com.onecard.access.entity.AccessSnapshotDelivery delivery,
                UUID commandId, DeviceCommandStatus status, DeviceCommandAckResult result, ObjectNode acknowledgement) {
            return new AccessSnapshotCommandVO(commandId, delivery.tenantId(), delivery.deviceId(), 1, status, result,
                    "c".repeat(64), result == null ? null : "d".repeat(64), acknowledgement,
                    result == null ? 0 : 1, delivery.expiresAt(), Instant.now());
        }

        @Override
        public void close() {
            dataSource.destroy();
        }
    }
}
