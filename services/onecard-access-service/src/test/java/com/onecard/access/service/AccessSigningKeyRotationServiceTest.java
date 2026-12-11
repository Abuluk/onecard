package com.onecard.access.service;

import com.onecard.access.config.AccessSnapshotSigningProperties;
import com.onecard.access.entity.AccessSigningKeyRotation;
import com.onecard.access.mapper.AccessDoorPolicyMapper;
import com.onecard.access.mapper.AccessSecurityAuditEventMapper;
import com.onecard.access.mapper.AccessSigningKeyRotationMapper;
import com.onecard.access.vo.AccessSigningKeyRotationVO;
import com.onecard.common.result.Result;
import com.onecard.device.api.DeviceSigningKeyRotationApi;
import com.onecard.device.api.dto.AccessSigningKeyRotationAction;
import com.onecard.device.api.dto.AccessSigningKeyRotationCommandDTO;
import com.onecard.device.api.dto.AccessSigningKeyRotationCommandVO;
import com.onecard.device.api.dto.DeviceCommandAckResult;
import com.onecard.device.api.dto.DeviceCommandStatus;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AccessSigningKeyRotationServiceTest {

    private static final Instant START_TIME = Instant.parse("2026-12-11T00:00:00Z");
    private static final String TENANT_ID = "school-a";
    private static final String OLD_KEY_ID = "phase7-test-key-v1";

    @TempDir
    Path directory;

    @Test
    void waitsForEveryControllerBeforeActivationAndRetiresAfterOldSnapshotExpiry() {
        try (TestContext context = context("access_key_rotation_success")) {
            context.seedAsset("door-1", "controller-1");
            context.seedAsset("door-2", "controller-2");
            context.seedOldKeySnapshots(OLD_KEY_ID);
            context.stubImmediateAcknowledgements();
            var originalKey = context.keyProvider().currentKey();

            AccessSigningKeyRotationVO created = context.service().start(TENANT_ID, "key-rotation-run-1",
                    "security-admin");
            assertThat(context.service().start(TENANT_ID, "key-rotation-run-1", "security-admin").rotationId())
                    .isEqualTo(created.rotationId());
            assertThatThrownBy(() -> context.service().start(TENANT_ID, "key-rotation-run-2", "security-admin"))
                    .hasMessageContaining("already active");

            context.service().processBatch(25);
            assertThat(context.service().find(TENANT_ID, created.rotationId()).acknowledgedCount()).isZero();
            context.service().processBatch(25);
            AccessSigningKeyRotationVO promoting = context.service().find(TENANT_ID, created.rotationId());
            assertThat(promoting.status()).isEqualTo(AccessSigningKeyRotation.Status.PROMOTING);
            assertThat(promoting.acknowledgedCount()).isZero();
            assertThat(context.keyProvider().currentKey(TENANT_ID).keyId()).isEqualTo(originalKey.keyId());

            context.service().processBatch(25);
            context.service().processBatch(25);
            AccessSigningKeyRotationVO retiring = context.service().find(TENANT_ID, created.rotationId());
            assertThat(retiring.status()).isEqualTo(AccessSigningKeyRotation.Status.RETIRING);
            assertThat(retiring.acknowledgedCount()).isZero();
            assertThat(context.keyProvider().currentKey(TENANT_ID).keyId()).isEqualTo(created.replacementKeyId());
            assertThat(retiring.retireAt()).isEqualTo(START_TIME.plusSeconds(300));

            context.clock().set(retiring.retireAt().minusSeconds(1));
            context.service().processBatch(25);
            assertThat(context.service().find(TENANT_ID, created.rotationId()).acknowledgedCount()).isZero();
            context.clock().set(retiring.retireAt().plusSeconds(1));
            context.service().processBatch(25);
            context.service().processBatch(25);

            AccessSigningKeyRotationVO completed = context.service().find(TENANT_ID, created.rotationId());
            assertThat(completed.status()).isEqualTo(AccessSigningKeyRotation.Status.COMPLETED);
            assertThat(completed.acknowledgedCount()).isEqualTo(2);
            assertThat(context.keyProvider().currentKey(TENANT_ID).keyId()).isEqualTo(created.replacementKeyId());
            assertThat(context.keyProvider().currentKey().keyId()).isEqualTo(OLD_KEY_ID);
            assertThat(context.keyProvider().findPublicKey(OLD_KEY_ID)).isNotNull();
            assertThat(context.keyProvider().currentKey("school-b").keyId()).isEqualTo(OLD_KEY_ID);
            assertThat(context.jdbc().queryForObject("SELECT COUNT(*) FROM access_security_audit_event "
                    + "WHERE tenant_id = ? AND event_type = 'KEY_ROTATION'", Integer.class, TENANT_ID))
                    .isGreaterThanOrEqualTo(8);
            assertThat(context.jdbc().queryForObject("SELECT active_rotation_id FROM access_signing_key_rotation_scope "
                    + "WHERE tenant_id = ?", String.class, TENANT_ID)).isNull();
        }
    }

    @Test
    void timesOutAnOfflineControllerWithoutActivatingOrRetainingTheStagedPrivateKey() {
        try (TestContext context = context("access_key_rotation_timeout")) {
            context.seedAsset("door-offline", "controller-offline");
            context.stubPreparePendingThenCancelAcknowledged();
            String activeKeyId = context.keyProvider().currentKey().keyId();
            AccessSigningKeyRotationVO created = context.service().start(TENANT_ID, "key-rotation-timeout",
                    "security-admin");

            context.service().processBatch(25);
            context.clock().set(created.timeoutAt().plusSeconds(1));
            context.service().processBatch(25);
            assertThat(context.service().find(TENANT_ID, created.rotationId()).status())
                    .isEqualTo(AccessSigningKeyRotation.Status.ABORTING);
            context.service().processBatch(25);
            context.service().processBatch(25);
            context.service().processBatch(25);
            context.service().processBatch(25);

            AccessSigningKeyRotationVO aborted = context.service().find(TENANT_ID, created.rotationId());
            assertThat(aborted.status()).isEqualTo(AccessSigningKeyRotation.Status.ABORTED);
            assertThat(aborted.failureCode()).isEqualTo("ROTATION_PHASE_TIMEOUT");
            assertThat(context.keyProvider().currentKey(TENANT_ID).keyId()).isEqualTo(activeKeyId);
            assertThat(context.keyProvider().findPublicKey(created.replacementKeyId())).isNull();
            assertThat(context.jdbc().queryForObject("SELECT active_rotation_id FROM access_signing_key_rotation_scope "
                    + "WHERE tenant_id = ?", String.class, TENANT_ID)).isNull();
        }
    }

    @Test
    void keepsTheOldSignerWhenAControllerRejectsPromotionAfterAnotherControllerPromoted() {
        try (TestContext context = context("access_key_rotation_partial_promotion")) {
            context.seedAsset("door-1", "controller-1");
            context.seedAsset("door-2", "controller-2");
            context.stubPromotionRejection("controller-2");
            String activeKeyId = context.keyProvider().currentKey().keyId();
            AccessSigningKeyRotationVO created = context.service().start(TENANT_ID, "key-rotation-rejected",
                    "security-admin");

            context.service().processBatch(25);
            context.service().processBatch(25);
            assertThat(context.service().find(TENANT_ID, created.rotationId()).status())
                    .isEqualTo(AccessSigningKeyRotation.Status.PROMOTING);
            context.service().processBatch(25);
            context.service().processBatch(25);
            context.service().processBatch(25);
            context.service().processBatch(25);

            AccessSigningKeyRotationVO aborted = context.service().find(TENANT_ID, created.rotationId());
            assertThat(aborted.status()).isEqualTo(AccessSigningKeyRotation.Status.ABORTED);
            assertThat(aborted.failureCode()).isEqualTo("DEVICE_REJECTED_PROMOTE");
            assertThat(context.keyProvider().currentKey(TENANT_ID).keyId()).isEqualTo(activeKeyId);
            assertThat(context.keyProvider().findPublicKey(created.replacementKeyId())).isNull();
            assertThat(context.jdbc().queryForObject("SELECT COUNT(*) FROM access_security_audit_event "
                    + "WHERE tenant_id = ? AND event_type = 'KEY_ROTATION' AND reason_code = 'ROTATION_ABORTED'",
                    Integer.class, TENANT_ID)).isEqualTo(1);
        }
    }

    @Test
    void rejectsRotationWhenAnApprovedControllerHasIncompleteInventory() {
        try (TestContext context = context("access_key_rotation_incomplete_asset")) {
            context.jdbc().update("INSERT INTO access_door_asset (tenant_id, door_id, device_id, door_type, "
                            + "security_zone, asset_status, lock_type, fire_interface, anti_passback, interlock_enabled, "
                            + "high_security, national_crypto_credential_required) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    TENANT_ID, "door-incomplete", "controller-incomplete", "EGRESS_ROUTE", "north-zone", "APPROVED",
                    "POWER_FAILS_OPEN", "FIRE_SIGNAL_INPUT", true, false, false, false);

            assertThatThrownBy(() -> context.service().start(TENANT_ID, "key-rotation-incomplete", "security-admin"))
                    .hasMessageContaining("complete door inventory");
            assertThat(context.keyProvider().currentKey().keyId()).isEqualTo(OLD_KEY_ID);
        }
    }

    private TestContext context(String databaseName) {
        SingleConnectionDataSource dataSource = new SingleConnectionDataSource(
                "jdbc:h2:mem:" + databaseName + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        AtomicReference<Instant> now = new AtomicReference<>(START_TIME);
        MutableClock clock = new MutableClock(now);
        DeviceSigningKeyRotationApi deviceApi = mock(DeviceSigningKeyRotationApi.class);
        AccessSnapshotSigningKeyProvider keyProvider = new AccessSnapshotSigningKeyProvider(
                new AccessSnapshotSigningProperties(OLD_KEY_ID, "Ed25519", null, null,
                        directory.resolve(databaseName + "-key-store.pk8").toString(), false));
        JsonMapper jsonMapper = JsonMapper.builder().build();
        AccessSecurityAuditEventService auditService = new AccessSecurityAuditEventService(
                new AccessSecurityAuditEventMapper(jdbc));
        AccessSigningKeyRotationService service = new AccessSigningKeyRotationService(
                new AccessSigningKeyRotationMapper(jdbc), new AccessDoorPolicyMapper(jdbc, jsonMapper), keyProvider,
                auditService, deviceApi, clock, new DataSourceTransactionManager(dataSource));
        return new TestContext(dataSource, jdbc, clock, keyProvider, service, deviceApi, jsonMapper);
    }

    private static void seedAsset(JdbcTemplate jdbc, String doorId, String deviceId) {
        jdbc.update("INSERT INTO access_door_asset (tenant_id, door_id, device_id, door_type, security_zone, "
                        + "asset_status, lock_type, fire_interface, anti_passback, interlock_enabled, high_security, "
                        + "national_crypto_credential_required, controller_model, firmware_version, protocol, "
                        + "comm_method, reader_protocol, local_capacity, offline_event_capacity, "
                        + "offline_cache_ttl_seconds) VALUES (?, ?, ?, 'EGRESS_ROUTE', 'north-zone', 'APPROVED', "
                        + "'POWER_FAILS_OPEN', 'FIRE_SIGNAL_INPUT', TRUE, FALSE, FALSE, FALSE, 'SIM-CONTROLLER', "
                        + "'1.0', 'SIM-PROTOCOL', 'TLS', 'OSDP-SC', 2000, 5000, 60)",
                TENANT_ID, doorId, deviceId);
    }

    private static void seedOldKeySnapshots(JdbcTemplate jdbc, String keyId) {
        Instant issuedAt = START_TIME.minusSeconds(10);
        jdbc.update("INSERT INTO access_policy_snapshot (snapshot_id, tenant_id, scope_ref, version, issued_at, "
                        + "expires_at, content_digest, payload_json) VALUES (?, ?, 'north-zone', 1, ?, ?, ?, ?)",
                UUID.randomUUID().toString(), TENANT_ID, Timestamp.from(issuedAt),
                Timestamp.from(START_TIME.plusSeconds(180)), "a".repeat(64), "{\"keyId\":\"" + keyId + "\"}");
        jdbc.update("INSERT INTO access_credential_snapshot (snapshot_id, tenant_id, scope_ref, version, issued_at, "
                        + "expires_at, content_digest, key_id, signature_algorithm, payload_json) "
                        + "VALUES (?, ?, 'north-zone', 1, ?, ?, ?, ?, 'Ed25519', '{}')",
                UUID.randomUUID().toString(), TENANT_ID, Timestamp.from(issuedAt),
                Timestamp.from(START_TIME.plusSeconds(120)), "b".repeat(64), keyId);
        jdbc.update("INSERT INTO access_consumption_snapshot (snapshot_id, tenant_id, scope_ref, version, issued_at, "
                        + "expires_at, content_digest, key_id, signature_algorithm, payload_json) "
                        + "VALUES (?, ?, 'north-zone', 1, ?, ?, ?, ?, 'Ed25519', '{}')",
                UUID.randomUUID().toString(), TENANT_ID, Timestamp.from(issuedAt),
                Timestamp.from(START_TIME.plusSeconds(240)), "c".repeat(64), keyId);
    }

    private static final class TestContext implements AutoCloseable {

        private final SingleConnectionDataSource dataSource;
        private final JdbcTemplate jdbc;
        private final MutableClock clock;
        private final AccessSnapshotSigningKeyProvider keyProvider;
        private final AccessSigningKeyRotationService service;
        private final DeviceSigningKeyRotationApi deviceApi;
        private final JsonMapper jsonMapper;
        private final Map<UUID, Command> commands = new ConcurrentHashMap<>();

        private TestContext(SingleConnectionDataSource dataSource, JdbcTemplate jdbc, MutableClock clock,
                AccessSnapshotSigningKeyProvider keyProvider, AccessSigningKeyRotationService service,
                DeviceSigningKeyRotationApi deviceApi, JsonMapper jsonMapper) {
            this.dataSource = dataSource;
            this.jdbc = jdbc;
            this.clock = clock;
            this.keyProvider = keyProvider;
            this.service = service;
            this.deviceApi = deviceApi;
            this.jsonMapper = jsonMapper;
        }

        private void seedAsset(String doorId, String deviceId) {
            AccessSigningKeyRotationServiceTest.seedAsset(jdbc, doorId, deviceId);
        }

        private void seedOldKeySnapshots(String keyId) {
            AccessSigningKeyRotationServiceTest.seedOldKeySnapshots(jdbc, keyId);
        }

        private void stubImmediateAcknowledgements() {
            when(deviceApi.createSigningKeyRotationCommand(anyString(), anyString(), anyString(), any()))
                    .thenAnswer(invocation -> {
                        String tenantId = invocation.getArgument(0);
                        String deviceId = invocation.getArgument(1);
                        AccessSigningKeyRotationCommandDTO request = invocation.getArgument(3);
                        UUID commandId = commandId(request.rotationId(), deviceId, request.action());
                        commands.put(commandId, new Command(tenantId, deviceId, request, true));
                        return Result.success(pendingCommand(commandId, tenantId, deviceId, request));
                    });
            when(deviceApi.getSigningKeyRotationCommand(anyString(), anyString(), any(UUID.class)))
                    .thenAnswer(invocation -> {
                        UUID commandId = invocation.getArgument(2);
                        Command command = commands.get(commandId);
                        return Result.success(acknowledgedCommand(commandId, command));
                    });
        }

        private void stubPendingAcknowledgements() {
            when(deviceApi.createSigningKeyRotationCommand(anyString(), anyString(), anyString(), any()))
                    .thenAnswer(invocation -> {
                        String tenantId = invocation.getArgument(0);
                        String deviceId = invocation.getArgument(1);
                        AccessSigningKeyRotationCommandDTO request = invocation.getArgument(3);
                        UUID commandId = commandId(request.rotationId(), deviceId, request.action());
                        commands.put(commandId, new Command(tenantId, deviceId, request, false));
                        return Result.success(pendingCommand(commandId, tenantId, deviceId, request));
                    });
            when(deviceApi.getSigningKeyRotationCommand(anyString(), anyString(), any(UUID.class)))
                    .thenAnswer(invocation -> {
                        UUID commandId = invocation.getArgument(2);
                        Command command = commands.get(commandId);
                        return Result.success(pendingCommand(commandId, command.tenantId(), command.deviceId(),
                                command.request()));
                    });
        }

        private void stubPreparePendingThenCancelAcknowledged() {
            when(deviceApi.createSigningKeyRotationCommand(anyString(), anyString(), anyString(), any()))
                    .thenAnswer(invocation -> {
                        String tenantId = invocation.getArgument(0);
                        String deviceId = invocation.getArgument(1);
                        AccessSigningKeyRotationCommandDTO request = invocation.getArgument(3);
                        UUID commandId = commandId(request.rotationId(), deviceId, request.action());
                        commands.put(commandId, new Command(tenantId, deviceId, request, false));
                        return Result.success(pendingCommand(commandId, tenantId, deviceId, request));
                    });
            when(deviceApi.getSigningKeyRotationCommand(anyString(), anyString(), any(UUID.class)))
                    .thenAnswer(invocation -> {
                        UUID commandId = invocation.getArgument(2);
                        Command command = commands.get(commandId);
                        if (command.request().action() == AccessSigningKeyRotationAction.CANCEL) {
                            return Result.success(acknowledgedCommand(commandId, command));
                        }
                        return Result.success(pendingCommand(commandId, command.tenantId(), command.deviceId(),
                                command.request()));
                    });
        }

        private void stubPromotionRejection(String rejectedDeviceId) {
            when(deviceApi.createSigningKeyRotationCommand(anyString(), anyString(), anyString(), any()))
                    .thenAnswer(invocation -> {
                        String tenantId = invocation.getArgument(0);
                        String deviceId = invocation.getArgument(1);
                        AccessSigningKeyRotationCommandDTO request = invocation.getArgument(3);
                        UUID commandId = commandId(request.rotationId(), deviceId, request.action());
                        commands.put(commandId, new Command(tenantId, deviceId, request, true));
                        return Result.success(pendingCommand(commandId, tenantId, deviceId, request));
                    });
            when(deviceApi.getSigningKeyRotationCommand(anyString(), anyString(), any(UUID.class)))
                    .thenAnswer(invocation -> {
                        UUID commandId = invocation.getArgument(2);
                        Command command = commands.get(commandId);
                        if (command.request().action() == AccessSigningKeyRotationAction.PROMOTE
                                && rejectedDeviceId.equals(command.deviceId())) {
                            return Result.success(rejectedCommand(commandId, command));
                        }
                        return Result.success(acknowledgedCommand(commandId, command));
                    });
        }

        private static UUID commandId(UUID rotationId, String deviceId, AccessSigningKeyRotationAction action) {
            return UUID.nameUUIDFromBytes((rotationId + "\n" + deviceId + "\n" + action)
                    .getBytes(StandardCharsets.UTF_8));
        }

        private AccessSigningKeyRotationCommandVO pendingCommand(UUID commandId, String tenantId, String deviceId,
                AccessSigningKeyRotationCommandDTO request) {
            return new AccessSigningKeyRotationCommandVO(commandId, tenantId, deviceId, 1,
                    DeviceCommandStatus.PENDING, null, null, request.expiresAt(), clock.instant());
        }

        private AccessSigningKeyRotationCommandVO acknowledgedCommand(UUID commandId, Command command) {
            ObjectNode payload = jsonMapper.createObjectNode();
            payload.put("rotationId", command.request().rotationId().toString());
            payload.put("action", command.request().action().name());
            payload.put("previousKeyId", command.request().previousKeyId());
            payload.put("replacementKeyId", command.request().replacementKeyId());
            payload.put("applied", true);
            return new AccessSigningKeyRotationCommandVO(commandId, command.tenantId(), command.deviceId(), 1,
                    DeviceCommandStatus.ACKNOWLEDGED, DeviceCommandAckResult.APPLIED, payload,
                    command.request().expiresAt(), clock.instant());
        }

        private AccessSigningKeyRotationCommandVO rejectedCommand(UUID commandId, Command command) {
            return new AccessSigningKeyRotationCommandVO(commandId, command.tenantId(), command.deviceId(), 1,
                    DeviceCommandStatus.ACKNOWLEDGED, DeviceCommandAckResult.REJECTED, null,
                    command.request().expiresAt(), clock.instant());
        }

        private JdbcTemplate jdbc() {
            return jdbc;
        }

        private MutableClock clock() {
            return clock;
        }

        private AccessSnapshotSigningKeyProvider keyProvider() {
            return keyProvider;
        }

        private AccessSigningKeyRotationService service() {
            return service;
        }

        @Override
        public void close() {
            dataSource.destroy();
        }

        private record Command(String tenantId, String deviceId, AccessSigningKeyRotationCommandDTO request,
                boolean acknowledged) {
        }
    }

    private static final class MutableClock extends Clock {

        private final AtomicReference<Instant> now;

        private MutableClock(AtomicReference<Instant> now) {
            this.now = now;
        }

        private void set(Instant value) {
            now.set(value);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }
}
