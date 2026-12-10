package com.onecard.access.service;

import com.onecard.access.config.AccessSnapshotSigningProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.nio.file.Files;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccessSnapshotSigningKeyProviderTest {

    @TempDir
    Path directory;

    @Test
    void generatesADevelopmentKeyStoreThatSurvivesProviderRestart() throws Exception {
        String keyStorePath = directory.resolve("access-snapshot-signing-key.pk8").toString();
        AccessSnapshotSigningProperties properties = new AccessSnapshotSigningProperties(
                "phase7-dev-key-v1", "Ed25519", null, null, keyStorePath, false);

        var first = new AccessSnapshotSigningKeyProvider(properties).currentKey();
        var reloaded = new AccessSnapshotSigningKeyProvider(properties).currentKey();

        assertThat(first.privateKey().getEncoded()).isEqualTo(reloaded.privateKey().getEncoded());
        assertThat(first.publicKey().getEncoded()).isEqualTo(reloaded.publicKey().getEncoded());
        Path keyStore = directory.resolve("access-snapshot-signing-key.pk8");
        assertThat(keyStore).exists();
        if (Files.getFileAttributeView(keyStore, PosixFileAttributeView.class) != null) {
            assertThat(Files.getPosixFilePermissions(keyStore))
                    .containsExactlyInAnyOrder(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
        } else {
            AclFileAttributeView aclView = Files.getFileAttributeView(keyStore, AclFileAttributeView.class);
            assertThat(aclView.getAcl()).hasSize(1);
            assertThat(aclView.getAcl().getFirst().principal()).isEqualTo(Files.getOwner(keyStore));
        }
    }

    @Test
    void rejectsAKeyStoreConfiguredForAnotherKeyIdentifier() {
        String keyStorePath = directory.resolve("access-snapshot-signing-key.pk8").toString();
        new AccessSnapshotSigningKeyProvider(new AccessSnapshotSigningProperties(
                "phase7-dev-key-v1", "Ed25519", null, null, keyStorePath, false)).currentKey();

        assertThatThrownBy(() -> new AccessSnapshotSigningKeyProvider(new AccessSnapshotSigningProperties(
                "phase7-dev-key-v2", "Ed25519", null, null, keyStorePath, false)).currentKey())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("does not match configuration");
    }
}
