package com.onecard.access.service;

import com.onecard.access.AccessApplication;
import com.onecard.access.api.dto.AccessCredentialSnapshotEntryDTO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = AccessApplication.class)
@ActiveProfiles("test")
class AccessSnapshotWorkloadBaselineTest {

    private static final int PERSON_COUNT = 8_000;
    private static final int SCOPE_COUNT = 100;
    private static final int ITEMS_PER_SCOPE = PERSON_COUNT / SCOPE_COUNT;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private AccessSnapshotService permissionSnapshots;

    @Autowired
    private AccessCredentialSnapshotService credentialSnapshots;

    @Autowired
    private AccessSnapshotSigningKeyProvider signingKeyProvider;

    @Test
    void buildsSignsAndPersistsPermissionAndCredentialSnapshotsForTheFixedSyntheticScale() {
        jdbc.update("DELETE FROM access_snapshot_refresh_scope");
        jdbc.update("DELETE FROM access_credential_snapshot");
        jdbc.update("DELETE FROM access_credential_snapshot_scope");
        jdbc.update("DELETE FROM access_policy_snapshot");
        jdbc.update("DELETE FROM access_snapshot_scope");
        jdbc.update("DELETE FROM access_permission");

        Instant issuedAt = Instant.now().minusSeconds(1);
        Instant validUntil = issuedAt.plus(Duration.ofDays(30));
        transactions.executeWithoutResult(status -> jdbc.batchUpdate(
                "INSERT INTO access_permission (permission_id, tenant_id, source_system, source_subject_ref, "
                        + "permission_ref, scope_ref, source_revision, valid_from, valid_until, status, content_digest, "
                        + "create_time, update_time) VALUES (?, 'phase7-load', 'synthetic-hr', ?, 'door-entry', ?, 1, "
                        + "?, ?, 'ACTIVE', ?, ?, ?)",
                syntheticPermissions(issuedAt, validUntil)));

        AccessSnapshotSigningKeyProvider.SigningKey key = signingKeyProvider.currentKey();
        List<Long> permissionLatencies = new ArrayList<>(SCOPE_COUNT);
        List<Long> credentialLatencies = new ArrayList<>(SCOPE_COUNT);
        Instant validFrom = issuedAt.minusSeconds(60);
        for (int scopeIndex = 0; scopeIndex < SCOPE_COUNT; scopeIndex++) {
            String scopeRef = scopeRef(scopeIndex);
            long permissionStartedAt = System.nanoTime();
            var permissionSnapshot = permissionSnapshots.createAndStore("phase7-load", scopeRef,
                    Duration.ofHours(1), key.keyId(), key.algorithm(), key.privateKey());
            permissionLatencies.add(System.nanoTime() - permissionStartedAt);
            assertThat(permissionSnapshot.payload().grants()).hasSize(ITEMS_PER_SCOPE);

            List<AccessCredentialSnapshotEntryDTO> credentials = credentialsForScope(scopeIndex, validFrom,
                    validUntil);
            long credentialStartedAt = System.nanoTime();
            var credentialSnapshot = credentialSnapshots.createAndStore("phase7-load", scopeRef, credentials,
                    Duration.ofHours(1), key.keyId(), key.algorithm(), key.privateKey());
            credentialLatencies.add(System.nanoTime() - credentialStartedAt);
            assertThat(credentialSnapshot.payload().credentials()).hasSize(ITEMS_PER_SCOPE);
        }

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_permission WHERE tenant_id = 'phase7-load'",
                Integer.class)).isEqualTo(PERSON_COUNT);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_policy_snapshot WHERE tenant_id = 'phase7-load'",
                Integer.class)).isEqualTo(SCOPE_COUNT);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_credential_snapshot WHERE tenant_id = 'phase7-load'",
                Integer.class)).isEqualTo(SCOPE_COUNT);
        System.out.println("PHASE7_ACCESS_SNAPSHOT_BASELINE=" + report(permissionLatencies, credentialLatencies));
    }

    private static List<Object[]> syntheticPermissions(Instant validFrom, Instant validUntil) {
        List<Object[]> rows = new ArrayList<>(PERSON_COUNT);
        for (int personIndex = 0; personIndex < PERSON_COUNT; personIndex++) {
            String subjectRef = String.format("person-%05d", personIndex);
            String scopeRef = scopeRef(personIndex % SCOPE_COUNT);
            rows.add(new Object[]{UUID.nameUUIDFromBytes(("phase7-person-" + personIndex)
                    .getBytes(java.nio.charset.StandardCharsets.US_ASCII)).toString(), subjectRef, scopeRef,
                    java.sql.Timestamp.from(validFrom), java.sql.Timestamp.from(validUntil), "a".repeat(64),
                    java.sql.Timestamp.from(validFrom), java.sql.Timestamp.from(validFrom)});
        }
        return rows;
    }

    private static List<AccessCredentialSnapshotEntryDTO> credentialsForScope(int scopeIndex,
            Instant validFrom, Instant validUntil) {
        List<AccessCredentialSnapshotEntryDTO> credentials = new ArrayList<>(ITEMS_PER_SCOPE);
        for (int offset = 0; offset < ITEMS_PER_SCOPE; offset++) {
            int personIndex = scopeIndex + offset * SCOPE_COUNT;
            credentials.add(new AccessCredentialSnapshotEntryDTO("credential-" + personIndex,
                    String.format("person-%05d", personIndex), "CARD_REFERENCE", false, false, true,
                    validFrom, validUntil, null, null));
        }
        return credentials;
    }

    private static String report(List<Long> permissionLatencies, List<Long> credentialLatencies) {
        long permissionTotal = permissionLatencies.stream().mapToLong(Long::longValue).sum();
        long credentialTotal = credentialLatencies.stream().mapToLong(Long::longValue).sum();
        return "{\"syntheticPeople\":" + PERSON_COUNT + ",\"scopes\":" + SCOPE_COUNT
                + ",\"permissionsPerScope\":" + ITEMS_PER_SCOPE + ",\"permissionSnapshotsTotalMs\":"
                + millis(permissionTotal) + ",\"permissionSnapshotLatencyMs\":" + percentiles(permissionLatencies)
                + ",\"credentialSnapshotsTotalMs\":" + millis(credentialTotal)
                + ",\"credentialSnapshotLatencyMs\":" + percentiles(credentialLatencies)
                + ",\"availableProcessors\":" + Runtime.getRuntime().availableProcessors()
                + ",\"maxHeapBytes\":" + Runtime.getRuntime().maxMemory() + "}";
    }

    private static String percentiles(List<Long> values) {
        List<Long> sorted = values.stream().sorted().toList();
        return "{\"p50\":" + millis(sorted.get((int) Math.ceil(sorted.size() * 0.50) - 1))
                + ",\"p95\":" + millis(sorted.get((int) Math.ceil(sorted.size() * 0.95) - 1))
                + ",\"p99\":" + millis(sorted.get((int) Math.ceil(sorted.size() * 0.99) - 1)) + "}";
    }

    private static long millis(long nanos) {
        return Math.round(nanos / 1_000_000.0);
    }

    private static String scopeRef(int scopeIndex) {
        return String.format("scope-%03d", scopeIndex);
    }
}
