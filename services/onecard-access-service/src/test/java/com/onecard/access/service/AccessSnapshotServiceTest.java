package com.onecard.access.service;

import com.onecard.access.AccessApplication;
import com.onecard.access.api.dto.AccessPermissionDTO;
import com.onecard.access.api.dto.AccessPermissionStatus;
import com.onecard.access.api.dto.SignedAccessSnapshotVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(classes = AccessApplication.class)
@ActiveProfiles("test")
class AccessSnapshotServiceTest {

    private static final Logger LOGGER = LoggerFactory.getLogger(AccessSnapshotServiceTest.class);

    @Autowired
    private AccessSnapshotService snapshotService;

    @Autowired
    private AccessPermissionSyncService permissionSyncService;

    @Autowired
    private AccessSnapshotCryptography cryptography;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper jsonMapper;

    @BeforeEach
    void clearSnapshotTables() {
        jdbc.update("DELETE FROM access_policy_snapshot");
        jdbc.update("DELETE FROM access_snapshot_scope");
        jdbc.update("DELETE FROM access_permission");
    }

    @Test
    void createsSignedFullSnapshotsWithMonotonicPerScopeVersions() throws Exception {
        KeyPair keyPair = keyPair();
        permissionSyncService.synchronize(permission("subject-1", "grant-1", 1,
                AccessPermissionStatus.ACTIVE));

        var first = snapshotService.createAndStore("school-a", "north-gate", Duration.ofHours(12),
                "access-key-v1", "Ed25519", keyPair.getPrivate());
        var second = snapshotService.createAndStore("school-a", "north-gate", Duration.ofHours(12),
                "access-key-v1", "Ed25519", keyPair.getPrivate());

        assertThat(first.payload().version()).isEqualTo(1);
        assertThat(second.payload().version()).isEqualTo(2);
        assertThat(first.payload().grants()).hasSize(1);
        assertThat(cryptography.verify(first, "access-key-v1", "Ed25519", keyPair.getPublic())).isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_policy_snapshot", Integer.class)).isEqualTo(2);
        String storedJson = jdbc.queryForObject("SELECT payload_json FROM access_policy_snapshot WHERE version = 1",
                String.class);
        SignedAccessSnapshotVO storedSnapshot = jsonMapper.readValue(storedJson, SignedAccessSnapshotVO.class);
        assertThat(storedSnapshot.keyId()).isEqualTo("access-key-v1");
        assertThat(cryptography.verify(storedSnapshot, "access-key-v1", "Ed25519", keyPair.getPublic())).isTrue();
    }

    @Test
    void rollsBackVersionAllocationWhenSnapshotSigningFails() throws Exception {
        KeyPair keyPair = keyPair();

        assertThatThrownBy(() -> snapshotService.createAndStore("school-a", "north-gate", Duration.ofHours(12),
                "access-key-v1", "UnknownSignatureAlgorithm", keyPair.getPrivate()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_snapshot_scope", Integer.class)).isZero();

        var snapshot = snapshotService.createAndStore("school-a", "north-gate", Duration.ofHours(12),
                "access-key-v1", "Ed25519", keyPair.getPrivate());

        assertThat(snapshot.payload().version()).isEqualTo(1);
    }

    @Test
    void buildsFullSnapshotsForSyntheticStageZeroScale() throws Exception {
        int personCount = 8_000;
        int syntheticScopeCount = 100;
        Instant now = Instant.now();
        Instant validFrom = now.minus(Duration.ofDays(1));
        Instant validUntil = now.plus(Duration.ofDays(3));
        Timestamp createdAt = Timestamp.from(now);
        String digest = "a".repeat(64);
        List<Object[]> permissions = new ArrayList<>(personCount);
        for (int index = 0; index < personCount; index++) {
            permissions.add(new Object[]{UUID.randomUUID().toString(), "school-a", "personnel-fixture",
                    "subject-" + index, "grant-" + index, "synthetic-scope-" + (index % syntheticScopeCount), 1,
                    Timestamp.from(validFrom), Timestamp.from(validUntil), "ACTIVE", digest, createdAt, createdAt});
        }
        jdbc.batchUpdate("INSERT INTO access_permission (permission_id, tenant_id, source_system, "
                        + "source_subject_ref, permission_ref, scope_ref, source_revision, valid_from, valid_until, "
                        + "status, content_digest, create_time, update_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                permissions);

        KeyPair keyPair = keyPair();
        List<Long> snapshotTimes = new ArrayList<>(syntheticScopeCount);
        long buildStarted = System.nanoTime();
        int totalGrantCount = 0;
        for (int index = 0; index < syntheticScopeCount; index++) {
            long snapshotStarted = System.nanoTime();
            var snapshot = snapshotService.createAndStore("school-a", "synthetic-scope-" + index,
                    Duration.ofDays(1), "phase7-load-test-key", "Ed25519", keyPair.getPrivate());
            snapshotTimes.add(System.nanoTime() - snapshotStarted);
            totalGrantCount += snapshot.payload().grants().size();
        }
        long buildElapsed = System.nanoTime() - buildStarted;

        assertThat(totalGrantCount).isEqualTo(personCount);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_policy_snapshot", Integer.class))
                .isEqualTo(syntheticScopeCount);

        snapshotTimes.sort(Comparator.naturalOrder());
        LOGGER.info("phase7_snapshot_load os={} java={} processors={} max_heap_bytes={} synthetic_people={} "
                        + "synthetic_scopes={} snapshots={} total_ms={} p50_ms={} p95_ms={} p99_ms={}",
                System.getProperty("os.name") + " " + System.getProperty("os.arch"),
                System.getProperty("java.version"), Runtime.getRuntime().availableProcessors(),
                Runtime.getRuntime().maxMemory(), personCount, syntheticScopeCount, syntheticScopeCount,
                buildElapsed / 1_000_000, percentileMillis(snapshotTimes, 0.50),
                percentileMillis(snapshotTimes, 0.95), percentileMillis(snapshotTimes, 0.99));
    }

    private static KeyPair keyPair() throws Exception {
        return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    }

    private static AccessPermissionDTO permission(String subjectRef, String permissionRef, long revision,
            AccessPermissionStatus status) {
        return new AccessPermissionDTO("school-a", "school-personnel-master", subjectRef, permissionRef,
                "north-gate", revision, Instant.now().minus(Duration.ofDays(1)),
                Instant.now().plus(Duration.ofDays(1)), status);
    }

    private static long percentileMillis(List<Long> sortedTimes, double percentile) {
        int index = (int) Math.ceil(percentile * sortedTimes.size()) - 1;
        return sortedTimes.get(index) / 1_000_000;
    }
}
