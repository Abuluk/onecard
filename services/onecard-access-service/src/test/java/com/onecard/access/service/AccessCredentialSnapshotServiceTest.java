package com.onecard.access.service;

import com.onecard.access.AccessApplication;
import com.onecard.access.api.dto.AccessCredentialSnapshotEntryDTO;
import com.onecard.access.api.dto.SignedAccessCredentialSnapshotVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(classes = AccessApplication.class)
@ActiveProfiles("test")
class AccessCredentialSnapshotServiceTest {

    @Autowired
    private AccessCredentialSnapshotService service;

    @Autowired
    private AccessSnapshotCryptography cryptography;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper jsonMapper;

    @BeforeEach
    void clearSnapshotTables() {
        jdbc.update("DELETE FROM access_snapshot_refresh_scope");
        jdbc.update("DELETE FROM access_credential_snapshot");
        jdbc.update("DELETE FROM access_credential_snapshot_scope");
    }

    @Test
    void createsAndStoresSignedCredentialSnapshotsWithIndependentScopeVersions() throws Exception {
        KeyPair keyPair = keyPair();
        var credential = credential("credential-a", null, null);

        var first = service.createAndStore("school-a", "north-campus", List.of(credential), Duration.ofHours(2),
                "credential-key-v1", "Ed25519", keyPair.getPrivate());
        var second = service.createAndStore("school-a", "north-campus", List.of(credential), Duration.ofHours(2),
                "credential-key-v1", "Ed25519", keyPair.getPrivate());

        assertThat(first.payload().version()).isEqualTo(1);
        assertThat(second.payload().version()).isEqualTo(2);
        assertThat(first.payload().credentials()).containsExactly(credential);
        assertThat(first.payload().expiresAt()).isEqualTo(first.payload().issuedAt().plus(Duration.ofHours(2)));
        assertThat(cryptography.verify(first, "credential-key-v1", "Ed25519", keyPair.getPublic())).isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_credential_snapshot", Integer.class)).isEqualTo(2);
        String storedJson = jdbc.queryForObject("SELECT payload_json FROM access_credential_snapshot WHERE version = 1",
                String.class);
        SignedAccessCredentialSnapshotVO stored = jsonMapper.readValue(storedJson,
                SignedAccessCredentialSnapshotVO.class);
        assertThat(cryptography.verify(stored, "credential-key-v1", "Ed25519", keyPair.getPublic())).isTrue();
    }

    @Test
    void rollsBackCredentialSnapshotVersionWhenSigningFails() throws Exception {
        KeyPair keyPair = keyPair();

        assertThatThrownBy(() -> service.createAndStore("school-a", "north-campus", List.of(credential("credential-a",
                null, null)), Duration.ofHours(2), "credential-key-v1", "UnknownSignatureAlgorithm",
                keyPair.getPrivate())).isInstanceOf(IllegalArgumentException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_credential_snapshot_scope", Integer.class)).isZero();

        var first = service.createAndStore("school-a", "north-campus", List.of(credential("credential-a", null, null)),
                Duration.ofHours(2), "credential-key-v1", "Ed25519", keyPair.getPrivate());
        assertThat(first.payload().version()).isEqualTo(1);
    }

    @Test
    void rejectsInvalidValidityAndDuplicateCredentialReferencesWithoutPersisting() throws Exception {
        KeyPair keyPair = keyPair();
        var first = credential("credential-a", null, null);
        var duplicate = credential("credential-a", null, null);

        assertThatThrownBy(() -> service.createAndStore("school-a", "north-campus", List.of(first, duplicate),
                Duration.ofHours(2), "credential-key-v1", "Ed25519", keyPair.getPrivate()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("invalid");
        assertThatThrownBy(() -> service.createAndStore("school-a", "north-campus", List.of(first), Duration.ZERO,
                "credential-key-v1", "Ed25519", keyPair.getPrivate())).isInstanceOf(IllegalArgumentException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_credential_snapshot", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_credential_snapshot_scope", Integer.class)).isZero();
    }

    private static AccessCredentialSnapshotEntryDTO credential(String credentialRef, Instant usedAt,
            Instant revokedAt) {
        Instant issuedAt = Instant.parse("2026-12-10T10:00:00Z");
        return new AccessCredentialSnapshotEntryDTO(credentialRef, "person-17", "QR", true, true,
                true, issuedAt.minusSeconds(60), issuedAt.plusSeconds(3600), usedAt, revokedAt);
    }

    private static KeyPair keyPair() throws Exception {
        return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    }
}
