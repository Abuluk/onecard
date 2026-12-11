package com.onecard.access.service;

import com.onecard.access.config.AccessSnapshotSigningProperties;
import com.onecard.access.api.dto.AccessCredentialSnapshotEntryDTO;
import com.onecard.access.api.dto.AccessPermissionDTO;
import com.onecard.access.api.dto.AccessPermissionStatus;
import com.onecard.access.api.dto.PersonnelAccessAssignmentDTO;
import com.onecard.access.api.dto.PersonnelAccessSyncBatchDTO;
import com.onecard.access.api.dto.PersonnelAccessSyncDTO;
import com.onecard.access.api.dto.PersonnelEmploymentStatus;
import com.onecard.access.api.dto.PersonnelMasterEventDTO;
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
import com.onecard.access.mapper.AccessConsumptionSnapshotMapper;
import com.onecard.access.mapper.PersonnelCredentialReferenceMapper;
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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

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
    void signsAndSendsDiningConsumptionLimitWithItsOwnAcknowledgement() throws Exception {
        try (Workflow workflow = Workflow.open("access_consumption_snapshot_delivery")) {
            workflow.seedDiningDoor("dining-door");
            var queued = workflow.inTransaction(() -> workflow.deliveryService.queueForDoor("school-a", "dining-door",
                    "phase7-consumption-snapshot", "test-operator"));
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

            var requestCaptor = forClass(AccessSnapshotCommandCreateDTO.class);
            verify(workflow.deviceApi).createAccessSnapshotCommand(eq("school-a"), eq("controller-1"), any(),
                    requestCaptor.capture());
            var request = requestCaptor.getValue();
            assertThat(request.signedConsumptionSnapshot()).isNotNull();
            assertThat(request.signedConsumptionSnapshot().path("payload").path("offlineLimitMinor").longValue())
                    .isEqualTo(2500L);
            assertThat(request.signedConsumptionSnapshot().path("payload").path("version").longValue()).isEqualTo(1L);

            ObjectNode acknowledgement = workflow.jsonMapper.createObjectNode();
            acknowledgement.put("snapshotVersion", queued.snapshotVersion());
            acknowledgement.put("snapshotDigest", queued.snapshotDigest());
            acknowledgement.put("consumptionSnapshotVersion", request.signedConsumptionSnapshot()
                    .path("payload").path("version").longValue());
            acknowledgement.put("consumptionSnapshotDigest", request.signedConsumptionSnapshot()
                    .path("contentDigest").asText());
            var applied = workflow.command(queued, commandId, DeviceCommandStatus.ACKNOWLEDGED,
                    DeviceCommandAckResult.APPLIED, acknowledgement);
            when(workflow.deviceApi.getAccessSnapshotCommand("school-a", "controller-1", commandId))
                    .thenReturn(Result.success(applied));

            workflow.coordinator.processBatch(10);

            assertThat(workflow.deliveryMapper.findById("school-a", queued.deliveryId()).status())
                    .isEqualTo(AccessSnapshotDeliveryStatus.APPLIED);
            assertThat(workflow.jdbc.queryForObject("SELECT COUNT(*) FROM access_consumption_snapshot "
                    + "WHERE tenant_id = 'school-a' AND scope_ref = 'north-zone'", Integer.class)).isEqualTo(1);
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

    @Test
    void hrRevocationReachesNormalAndHighSecurityControllersWithinTheirDevelopmentTargets() {
        try (Workflow workflow = Workflow.open("access_hr_revocation_sla")) {
            workflow.seedDoor("door-online");
            workflow.seedHighSecurityDoor("door-high-security");
            Map<UUID, AccessSnapshotCommandCreateDTO> requests = new ConcurrentHashMap<>();
            when(workflow.deviceApi.createAccessSnapshotCommand(eq("school-a"), any(), any(), any()))
                    .thenAnswer(invocation -> {
                        String terminalId = invocation.getArgument(1);
                        AccessSnapshotCommandCreateDTO request = invocation.getArgument(3);
                        UUID commandId = UUID.nameUUIDFromBytes((terminalId + request.snapshotId())
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        requests.put(commandId, request);
                        return Result.success(new AccessSnapshotCommandVO(commandId, "school-a", terminalId, 1,
                                DeviceCommandStatus.PENDING, null, "a".repeat(64), null, null, 0,
                                request.expiresAt(), Instant.now()));
                    });
            when(workflow.deviceApi.getAccessSnapshotCommand(eq("school-a"), any(), any()))
                    .thenAnswer(invocation -> {
                        String terminalId = invocation.getArgument(1);
                        UUID commandId = invocation.getArgument(2);
                        AccessSnapshotCommandCreateDTO request = requests.get(commandId);
                        ObjectNode acknowledgement = acknowledgement(workflow.jsonMapper, request);
                        AccessSnapshotCommandVO command = new AccessSnapshotCommandVO(commandId, "school-a",
                                terminalId, 1, DeviceCommandStatus.ACKNOWLEDGED, DeviceCommandAckResult.APPLIED,
                                "a".repeat(64), "b".repeat(64), acknowledgement, 1, request.expiresAt(), Instant.now());
                        return Result.success(command);
                    });

            workflow.inTransaction(() -> workflow.personnelIngestionService.synchronize("school-a",
                    personnelBatch(1, PersonnelEmploymentStatus.ACTIVE,
                            personnelAssignment("north-egress", "north-zone"),
                            personnelAssignment("secure-room", "high-zone"))));
            workflow.coordinator.processBatch(10);
            assertThat(workflow.jdbc.queryForObject("SELECT COUNT(*) FROM access_snapshot_delivery "
                    + "WHERE delivery_status = 'APPLIED'", Integer.class)).isEqualTo(2);

            long revocationStartedAt = System.nanoTime();
            workflow.inTransaction(() -> workflow.personnelIngestionService.synchronize("school-a",
                    personnelBatch(2, PersonnelEmploymentStatus.TERMINATED)));
            assertThat(workflow.jdbc.queryForObject("SELECT COUNT(*) FROM access_permission "
                    + "WHERE tenant_id = 'school-a' AND status = 'ACTIVE'", Integer.class)).isZero();
            assertThat(workflow.jdbc.queryForObject("SELECT COUNT(*) FROM access_snapshot_refresh_scope "
                    + "WHERE tenant_id = 'school-a' AND processed_revision < requested_revision", Integer.class))
                    .isEqualTo(2);
            workflow.coordinator.processBatch(10);
            long elapsedMillis = (System.nanoTime() - revocationStartedAt) / 1_000_000;

            assertThat(workflow.jdbc.queryForObject("SELECT COUNT(*) FROM access_snapshot_delivery "
                    + "WHERE delivery_status = 'APPLIED'", Integer.class)).isEqualTo(4);
            assertThat(workflow.jdbc.queryForObject("SELECT COUNT(*) FROM access_policy_snapshot "
                    + "WHERE scope_ref IN ('north-zone', 'high-zone') AND payload_json LIKE '%\"grants\":[]%'",
                    Integer.class)).isEqualTo(2);
            assertThat(elapsedMillis).as("simulated online revocation through controller ACK")
                    .isLessThan(10_000L);
            System.out.println("PHASE7_ACCESS_REVOCATION_E2E={\"normalDoorTargetMs\":60000,"
                    + "\"highSecurityTargetMs\":10000,\"normalAndHighSecurityElapsedMs\":"
                    + elapsedMillis + ",\"appliedControllerAcknowledgements\":2}");
        }
    }

    @Test
    void revokesOnePersonAcrossEightThousandPermissionsAndOneHundredHighSecurityControllers() {
        try (Workflow workflow = Workflow.open("access_hr_revocation_100_doors")) {
            List<PersonnelAccessAssignmentDTO> assignments = new java.util.ArrayList<>(100);
            for (int scopeIndex = 0; scopeIndex < 100; scopeIndex++) {
                String suffix = String.format("%03d", scopeIndex);
                String scopeRef = "high-zone-" + suffix;
                assignments.add(personnelAssignment("door-entry-" + suffix, scopeRef));
                workflow.seedHighSecurityDoor("high-door-" + suffix, "high-controller-" + suffix, scopeRef);
            }
            workflow.inTransaction(() -> {
                workflow.personnelIngestionService.synchronize("school-a",
                        personnelBatch(1, PersonnelEmploymentStatus.ACTIVE,
                                assignments.toArray(PersonnelAccessAssignmentDTO[]::new)));
                workflow.jdbc.update("DELETE FROM access_snapshot_refresh_scope WHERE tenant_id = 'school-a'");
                List<Object[]> additionalPeople = new java.util.ArrayList<>(7_900);
                Instant validFrom = Instant.now().minusSeconds(60);
                Instant validUntil = Instant.now().plusSeconds(3600);
                for (int scopeIndex = 0; scopeIndex < 100; scopeIndex++) {
                    String scopeRef = "high-zone-" + String.format("%03d", scopeIndex);
                    for (int personIndex = 0; personIndex < 79; personIndex++) {
                        String subjectRef = "synthetic-" + String.format("%03d-%02d", scopeIndex, personIndex);
                        additionalPeople.add(new Object[]{UUID.randomUUID().toString(), "school-a", "hr-master",
                                subjectRef, "door-entry", scopeRef, 1L, java.sql.Timestamp.from(validFrom),
                                java.sql.Timestamp.from(validUntil), "ACTIVE", "c".repeat(64),
                                java.sql.Timestamp.from(validFrom), java.sql.Timestamp.from(validFrom)});
                    }
                }
                workflow.jdbc.batchUpdate("INSERT INTO access_permission (permission_id, tenant_id, source_system, "
                                + "source_subject_ref, permission_ref, scope_ref, source_revision, valid_from, "
                                + "valid_until, status, content_digest, create_time, update_time) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", additionalPeople);
                return null;
            });
            assertThat(workflow.jdbc.queryForObject("SELECT COUNT(*) FROM access_permission WHERE tenant_id = ? "
                    + "AND status = 'ACTIVE'", Integer.class, "school-a")).isEqualTo(8_000);

            Map<UUID, AccessSnapshotCommandCreateDTO> requests = new ConcurrentHashMap<>();
            when(workflow.deviceApi.createAccessSnapshotCommand(eq("school-a"), any(), any(), any()))
                    .thenAnswer(invocation -> {
                        String terminalId = invocation.getArgument(1);
                        AccessSnapshotCommandCreateDTO request = invocation.getArgument(3);
                        UUID commandId = UUID.randomUUID();
                        requests.put(commandId, request);
                        return Result.success(new AccessSnapshotCommandVO(commandId, "school-a", terminalId, 1,
                                DeviceCommandStatus.PENDING, null, "a".repeat(64), null, null, 0,
                                request.expiresAt(), Instant.now()));
                    });
            when(workflow.deviceApi.getAccessSnapshotCommand(eq("school-a"), any(), any()))
                    .thenAnswer(invocation -> {
                        String terminalId = invocation.getArgument(1);
                        UUID commandId = invocation.getArgument(2);
                        AccessSnapshotCommandCreateDTO request = requests.get(commandId);
                        ObjectNode acknowledgement = acknowledgement(workflow.jsonMapper, request);
                        return Result.success(new AccessSnapshotCommandVO(commandId, "school-a", terminalId, 1,
                                DeviceCommandStatus.ACKNOWLEDGED, DeviceCommandAckResult.APPLIED,
                                "a".repeat(64), "b".repeat(64), acknowledgement, 1,
                                request.expiresAt(), Instant.now()));
                    });

            long startedAt = System.nanoTime();
            workflow.inTransaction(() -> workflow.personnelIngestionService.synchronize("school-a",
                    personnelBatch(2, PersonnelEmploymentStatus.TERMINATED)));
            assertThat(workflow.jdbc.queryForObject("SELECT COUNT(*) FROM access_permission "
                    + "WHERE tenant_id = 'school-a' AND source_subject_ref = 'person-00017' "
                    + "AND status = 'ACTIVE'", Integer.class)).isZero();
            assertThat(workflow.jdbc.queryForObject("SELECT COUNT(*) FROM access_snapshot_refresh_scope "
                    + "WHERE tenant_id = 'school-a' AND processed_revision < requested_revision", Integer.class))
                    .isEqualTo(100);
            int deliveriesQueuedAndAcknowledged = workflow.coordinator.processBatch(500);
            long elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000;

            assertThat(deliveriesQueuedAndAcknowledged).isEqualTo(100);
            assertThat(workflow.jdbc.queryForObject("SELECT COUNT(*) FROM access_snapshot_delivery "
                    + "WHERE delivery_status = 'APPLIED'", Integer.class)).isEqualTo(100);
            assertThat(workflow.jdbc.queryForObject("SELECT COUNT(*) FROM access_policy_snapshot "
                    + "WHERE payload_json LIKE '%synthetic-%'", Integer.class)).isEqualTo(100);
            assertThat(workflow.jdbc.queryForObject("SELECT COUNT(*) FROM access_policy_snapshot "
                    + "WHERE payload_json LIKE '%person-00017%'", Integer.class)).isZero();
            assertThat(workflow.jdbc.queryForObject("SELECT COUNT(*) FROM access_policy_snapshot "
                    + "WHERE tenant_id = 'school-a'", Integer.class)).isEqualTo(100);
            assertThat(elapsedMillis).as("8000-person revocation to 100 high-security controller ACKs")
                    .isLessThan(10_000L);
            System.out.println("PHASE7_ACCESS_REVOCATION_LOAD={\"syntheticPermissions\":8000,"
                    + "\"highSecurityControllers\":100,\"controllerAcknowledgements\":"
                    + deliveriesQueuedAndAcknowledged + ",\"elapsedMs\":" + elapsedMillis
                    + ",\"targetMs\":10000}");
        }
    }

    @Test
    void mapsTheOpaqueHrCardReferenceIntoItsSeparateCredentialSnapshotAndAuditsRemoval() {
        try (Workflow workflow = Workflow.open("access_hr_credential_snapshot")) {
            workflow.seedDoor("door-card-reference");
            PersonnelMasterEventDTO hired = new PersonnelMasterEventDTO(UUID.randomUUID(), 1, "person-00017",
                    "Synthetic Person", "DEPT-02", "FORMAL", PersonnelEmploymentStatus.ACTIVE,
                    "document-ref-ignored", java.time.LocalDate.parse("2021-03-01"), null,
                    "opaque-card-reference-17");
            workflow.inTransaction(() -> workflow.personnelIngestionService.synchronize("school-a",
                    new PersonnelAccessSyncBatchDTO(List.of(new PersonnelAccessSyncDTO(hired,
                            List.of(personnelAssignment("north-egress", "north-zone")))))));

            String issuedCredentialSnapshot = workflow.credentialSnapshotMapper.findLatestPayloadJson(
                    "school-a", "north-zone");
            assertThat(issuedCredentialSnapshot).contains("opaque-card-reference-17", "person-00017");
            assertThat(issuedCredentialSnapshot).doesNotContain("document-ref-ignored", "Synthetic Person");
            var queued = workflow.inTransaction(() -> workflow.deliveryService.queueForDoor("school-a",
                    "door-card-reference", "phase7-card-credential", "test-operator"));
            var bundle = workflow.jsonMapper.readTree(queued.signedSnapshotJson());
            assertThat(bundle.path("signedCredentialSnapshot").path("payload").path("credentials").get(0)
                    .path("credentialRef").asText()).isEqualTo("opaque-card-reference-17");
            assertThat(bundle.path("signedSnapshot").path("payload").toString())
                    .doesNotContain("opaque-card-reference-17");

            PersonnelMasterEventDTO terminated = new PersonnelMasterEventDTO(UUID.randomUUID(), 2, "person-00017",
                    "Synthetic Person", "DEPT-02", "FORMAL", PersonnelEmploymentStatus.TERMINATED,
                    "document-ref-ignored", java.time.LocalDate.parse("2021-03-01"),
                    java.time.LocalDate.parse("2026-12-11"), "opaque-card-reference-17");
            workflow.inTransaction(() -> workflow.personnelIngestionService.synchronize("school-a",
                    new PersonnelAccessSyncBatchDTO(List.of(new PersonnelAccessSyncDTO(terminated, List.of())))));

            String revokedCredentialSnapshot = workflow.credentialSnapshotMapper.findLatestPayloadJson(
                    "school-a", "north-zone");
            assertThat(revokedCredentialSnapshot).contains("\"credentials\":[]");
            assertThat(workflow.jdbc.queryForObject("SELECT COUNT(*) FROM access_security_audit_event "
                    + "WHERE event_type = 'REVOCATION' AND reason_code = 'HR_CREDENTIAL_REVOKED' "
                    + "AND credential_ref = 'opaque-card-reference-17'", Integer.class)).isEqualTo(1);
        }
    }

    @Test
    void deliversCredentialReferencesInTheFirstSnapshotWhenPersonnelArrivesBeforeTheDoorPolicy() {
        try (Workflow workflow = Workflow.open("access_hr_before_door_policy")) {
            PersonnelMasterEventDTO hired = new PersonnelMasterEventDTO(UUID.randomUUID(), 1, "person-before-policy",
                    "Synthetic Person", "DEPT-02", "FORMAL", PersonnelEmploymentStatus.ACTIVE,
                    "document-ref-ignored", java.time.LocalDate.parse("2021-03-01"), null,
                    "opaque-card-reference-before-policy");
            workflow.inTransaction(() -> workflow.personnelIngestionService.synchronize("school-a",
                    new PersonnelAccessSyncBatchDTO(List.of(new PersonnelAccessSyncDTO(hired,
                            List.of(personnelAssignment("north-egress", "north-zone")))))));
            workflow.seedDoor("door-before-policy");

            Map<UUID, AccessSnapshotCommandCreateDTO> requests = new ConcurrentHashMap<>();
            when(workflow.deviceApi.createAccessSnapshotCommand(eq("school-a"), any(), any(), any()))
                    .thenAnswer(invocation -> {
                        String terminalId = invocation.getArgument(1);
                        AccessSnapshotCommandCreateDTO request = invocation.getArgument(3);
                        UUID commandId = UUID.randomUUID();
                        requests.put(commandId, request);
                        return Result.success(new AccessSnapshotCommandVO(commandId, "school-a", terminalId, 1,
                                DeviceCommandStatus.PENDING, null, "a".repeat(64), null, null, 0,
                                request.expiresAt(), Instant.now()));
                    });
            when(workflow.deviceApi.getAccessSnapshotCommand(eq("school-a"), any(), any()))
                    .thenAnswer(invocation -> {
                        String terminalId = invocation.getArgument(1);
                        UUID commandId = invocation.getArgument(2);
                        AccessSnapshotCommandCreateDTO request = requests.get(commandId);
                        ObjectNode ack = acknowledgement(workflow.jsonMapper, request);
                        return Result.success(new AccessSnapshotCommandVO(commandId, "school-a", terminalId, 1,
                                DeviceCommandStatus.ACKNOWLEDGED, DeviceCommandAckResult.APPLIED,
                                "a".repeat(64), "b".repeat(64), ack, 1, request.expiresAt(), Instant.now()));
                    });

            workflow.coordinator.processBatch(10);

            var deliveryJson = workflow.jdbc.queryForObject("SELECT signed_snapshot_json "
                    + "FROM access_snapshot_delivery WHERE door_id = 'door-before-policy'", String.class);
            assertThat(deliveryJson).contains("opaque-card-reference-before-policy", "person-before-policy");
            assertThat(deliveryJson).doesNotContain("Synthetic Person", "DEPT-02", "document-ref-ignored");
            assertThat(workflow.jdbc.queryForObject("SELECT COUNT(*) FROM access_snapshot_delivery "
                    + "WHERE door_id = 'door-before-policy' AND delivery_status = 'APPLIED'", Integer.class)).isEqualTo(1);
        }
    }

    private static PersonnelAccessSyncBatchDTO personnelBatch(long revision, PersonnelEmploymentStatus status,
            PersonnelAccessAssignmentDTO... assignments) {
        PersonnelMasterEventDTO event = new PersonnelMasterEventDTO(UUID.randomUUID(), revision, "person-00017",
                "Synthetic Person", "DEPT-02", "FORMAL", status, "document-ref-ignored",
                java.time.LocalDate.parse("2021-03-01"), null, "card-ref-ignored");
        return new PersonnelAccessSyncBatchDTO(List.of(new PersonnelAccessSyncDTO(event, List.of(assignments))));
    }

    private static PersonnelAccessAssignmentDTO personnelAssignment(String permissionRef, String scopeRef) {
        return new PersonnelAccessAssignmentDTO(permissionRef, scopeRef, Instant.parse("2026-12-10T00:00:00Z"),
                Instant.parse("2027-12-10T00:00:00Z"));
    }

    private static ObjectNode acknowledgement(JsonMapper jsonMapper, AccessSnapshotCommandCreateDTO request) {
        ObjectNode payload = jsonMapper.createObjectNode();
        payload.put("snapshotVersion", request.snapshotVersion());
        payload.put("snapshotDigest", request.snapshotDigest());
        if (request.signedCredentialSnapshot() != null) {
            payload.put("credentialSnapshotVersion", request.signedCredentialSnapshot().path("payload")
                    .path("version").longValue());
            payload.put("credentialSnapshotDigest", request.signedCredentialSnapshot().path("contentDigest").asText());
        }
        if (request.signedConsumptionSnapshot() != null) {
            payload.put("consumptionSnapshotVersion", request.signedConsumptionSnapshot().path("payload")
                    .path("version").longValue());
            payload.put("consumptionSnapshotDigest", request.signedConsumptionSnapshot().path("contentDigest").asText());
        }
        return payload;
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
        private final PersonnelCredentialReferenceMapper credentialReferenceMapper;
        private final AccessConsumptionSnapshotMapper consumptionSnapshotMapper;
        private final AccessSnapshotSigningKeyProvider signingProvider;
        private final AccessCredentialSnapshotService credentialSnapshotService;
        private final AccessConsumptionSnapshotService consumptionSnapshotService;
        private final AccessPermissionSyncService permissionSyncService;
        private final PersonnelAccessIngestionService personnelIngestionService;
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
            credentialReferenceMapper = new PersonnelCredentialReferenceMapper(jdbc);
            consumptionSnapshotMapper = new AccessConsumptionSnapshotMapper(jdbc);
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
            refreshMapper = new AccessSnapshotRefreshMapper(jdbc);
            credentialSnapshotService = new AccessCredentialSnapshotService(credentialSnapshotMapper, refreshMapper,
                    crypto, jsonMapper, jakarta.validation.Validation.buildDefaultValidatorFactory().getValidator(),
                    clock);
            consumptionSnapshotService = new AccessConsumptionSnapshotService(consumptionSnapshotMapper, crypto,
                    jsonMapper, jakarta.validation.Validation.buildDefaultValidatorFactory().getValidator(), clock);
            deliveryService = new AccessSnapshotDeliveryService(doorPolicyMapper, credentialSnapshotMapper,
                    credentialReferenceMapper, consumptionSnapshotMapper, deliveryMapper, auditService,
                    snapshotService, credentialSnapshotService, consumptionSnapshotService, signingProvider,
                    jsonMapper, clock);
            permissionSyncService = new AccessPermissionSyncService(new AccessPermissionMapper(jdbc),
                    securityAuditService, refreshMapper, jsonMapper, clock);
            personnelIngestionService = new PersonnelAccessIngestionService(
                    new com.onecard.access.mapper.PersonnelAccessEventMapper(jdbc), permissionMapper, refreshMapper,
                    doorPolicyMapper, credentialReferenceMapper, credentialSnapshotService, signingProvider,
                    securityAuditService, new PersonnelAccessMappingService(), permissionSyncService, jsonMapper, clock);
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

        private void seedDiningDoor(String doorId) {
            Instant now = Instant.now();
            inTransaction(() -> {
                DoorAsset asset = new DoorAsset("school-a", doorId, "controller-1", DoorType.DINING_CONSUMPTION,
                        "north-zone", DoorAsset.AssetStatus.APPROVED, DoorAsset.LockType.POWER_FAILS_OPEN,
                        DoorAsset.FireInterface.DRY_CONTACT, true, false, false, false, null, null,
                        "synthetic-fire-test", "dev-controller-v1", "1.2.3", "dev-access-v1", "TLS_TCP",
                        "OSDP_SC", 1200, 8000, 60L);
                doorPolicyMapper.saveAsset(asset, now);
                DoorPolicy policy = new DoorPolicy("school-a", DoorType.DINING_CONSUMPTION, "north-zone", 1,
                        DoorPolicy.PolicyStatus.PUBLISHED,
                        new DoorPolicy.FireReview(DoorPolicy.FireAction.ALLOW_PASSAGE_FREEZE_DEBIT,
                                DoorPolicy.PowerLossBehavior.FAIL_OPEN, true, "synthetic-fire-test"),
                        new DoorPolicy.OfflineSettings(DoorPolicy.NetworkMode.LOCAL_CACHE, 100, 60L, 60L,
                                60L, 80, new BigDecimal("25.00"), new BigDecimal("100.00"), List.of(),
                                true, "synthetic-consumption-cap"),
                        new DoorPolicy.SnapshotTtls(60L, 60L, 30L),
                        new DoorPolicy.CapacityPlan(100, new BigDecimal("1.2")));
                doorPolicyMapper.allocateNextPolicyVersion("school-a", DoorType.DINING_CONSUMPTION,
                        "north-zone", now);
                doorPolicyMapper.insertPolicy(policy, "[]", now);
                return null;
            });
        }

        private void seedHighSecurityDoor(String doorId) {
            seedHighSecurityDoor(doorId, "controller-high", "high-zone");
        }

        private void seedHighSecurityDoor(String doorId, String controllerId, String securityZone) {
            Instant now = Instant.now();
            inTransaction(() -> {
                DoorAsset asset = new DoorAsset("school-a", doorId, controllerId, DoorType.HIGH_SECURITY,
                        securityZone, DoorAsset.AssetStatus.APPROVED, DoorAsset.LockType.POWER_FAILS_SECURE,
                        DoorAsset.FireInterface.FIRE_SIGNAL_INPUT, true, false, true, false, 60L, true,
                        "synthetic-fire-test", "dev-high-security-controller-v1", "1.2.3", "dev-access-v1",
                        "TLS_TCP", "OSDP_SC", 1200, 8000, 10L);
                doorPolicyMapper.saveAsset(asset, now);
                DoorPolicy policy = new DoorPolicy("school-a", DoorType.HIGH_SECURITY, securityZone, 1,
                        DoorPolicy.PolicyStatus.PUBLISHED,
                        new DoorPolicy.FireReview(DoorPolicy.FireAction.RELEASE_AND_ALERT,
                                DoorPolicy.PowerLossBehavior.FAIL_SECURE_WITH_UPS, true, "synthetic-fire-test"),
                        new DoorPolicy.OfflineSettings(DoorPolicy.NetworkMode.LOCAL_CACHE, 100, 10L, 10L, 10L,
                                20, null, null, List.of(DoorPolicy.RecoveryStep.SYNCHRONIZE_CLOCK,
                                        DoorPolicy.RecoveryStep.APPLY_ACCESS_SNAPSHOT,
                                        DoorPolicy.RecoveryStep.APPLY_CREDENTIAL_SNAPSHOT,
                                        DoorPolicy.RecoveryStep.APPLY_CONSUMPTION_SNAPSHOT,
                                        DoorPolicy.RecoveryStep.UPLOAD_EVENTS), true, null),
                        new DoorPolicy.SnapshotTtls(10L, 10L, 10L),
                        new DoorPolicy.CapacityPlan(100, new BigDecimal("1.2")));
                doorPolicyMapper.allocateNextPolicyVersion("school-a", DoorType.HIGH_SECURITY, securityZone, now);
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
