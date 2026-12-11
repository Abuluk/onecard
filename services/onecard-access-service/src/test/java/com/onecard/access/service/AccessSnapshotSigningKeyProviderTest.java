package com.onecard.access.service;

import com.onecard.access.config.AccessSnapshotSigningProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.nio.file.Files;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Base64;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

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

    @Test
    void stagesAndActivatesANewKeyAcrossProviderRestart() {
        String keyStorePath = directory.resolve("access-snapshot-signing-key.pk8").toString();
        AccessSnapshotSigningProperties properties = new AccessSnapshotSigningProperties(
                "phase7-dev-key-v1", "Ed25519", null, null, keyStorePath, false);
        AccessSnapshotSigningKeyProvider firstProvider = new AccessSnapshotSigningKeyProvider(properties);
        var originalKey = firstProvider.currentKey();

        var stagedKey = firstProvider.prepareNextKey("phase7-dev-key-v2");

        assertThat(firstProvider.currentKey().keyId()).isEqualTo("phase7-dev-key-v1");
        assertThat(stagedKey.publicKeyX509Base64()).isNotBlank();
        firstProvider.activateKey(stagedKey.keyId());
        AccessSnapshotSigningKeyProvider restarted = new AccessSnapshotSigningKeyProvider(properties);

        assertThat(restarted.currentKey().keyId()).isEqualTo("phase7-dev-key-v2");
        assertThat(restarted.currentKey().publicKey().getEncoded())
                .isEqualTo(Base64.getDecoder().decode(stagedKey.publicKeyX509Base64()));
        assertThat(restarted.findPublicKey(originalKey.keyId())).isNotNull();
    }

    @Test
    void doesNotAllowRetiringTheActiveKeyAndPersistsRetirementOfTheOldKey() {
        String keyStorePath = directory.resolve("access-snapshot-signing-key.pk8").toString();
        AccessSnapshotSigningProperties properties = new AccessSnapshotSigningProperties(
                "phase7-dev-key-v1", "Ed25519", null, null, keyStorePath, false);
        AccessSnapshotSigningKeyProvider provider = new AccessSnapshotSigningKeyProvider(properties);
        provider.currentKey();
        provider.prepareNextKey("phase7-dev-key-v2");
        provider.activateKey("phase7-dev-key-v2");

        assertThatThrownBy(() -> provider.retireKey("phase7-dev-key-v2"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("active");
        provider.retireKey("phase7-dev-key-v1");

        AccessSnapshotSigningKeyProvider restarted = new AccessSnapshotSigningKeyProvider(properties);
        assertThat(restarted.currentKey().keyId()).isEqualTo("phase7-dev-key-v2");
        assertThat(restarted.findPublicKey("phase7-dev-key-v1")).isNotNull();
        assertThat(restarted.currentKey("school-b").keyId()).isEqualTo("phase7-dev-key-v1");
    }

    @Test
    void rejectsKeyRotationWithoutPersistentKeyStore() {
        AccessSnapshotSigningKeyProvider provider = new AccessSnapshotSigningKeyProvider(
                new AccessSnapshotSigningProperties("phase7-dev-key-v1", "Ed25519", null, null, null, true));
        provider.currentKey();

        assertThatThrownBy(() -> provider.prepareNextKey("phase7-dev-key-v2"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("persistent key store");
    }

    @Test
    void rotatesKeysPerTenantWithoutChangingOtherTenantSigners() {
        String keyStorePath = directory.resolve("tenant-access-signing-key.pk8").toString();
        AccessSnapshotSigningProperties properties = new AccessSnapshotSigningProperties(
                "phase7-dev-key-v1", "Ed25519", null, null, keyStorePath, false);
        AccessSnapshotSigningKeyProvider provider = new AccessSnapshotSigningKeyProvider(properties);
        var defaultKey = provider.currentKey();
        var replacement = provider.prepareNextKey("phase7-dev-key-school-a-v2");
        provider.activateKey("school-a", replacement.keyId());

        assertThat(provider.currentKey("school-a").keyId()).isEqualTo(replacement.keyId());
        assertThat(provider.currentKey("school-b").keyId()).isEqualTo(defaultKey.keyId());
        provider.retireKey("school-a", defaultKey.keyId());

        AccessSnapshotSigningKeyProvider restarted = new AccessSnapshotSigningKeyProvider(properties);
        assertThat(restarted.currentKey("school-a").keyId()).isEqualTo(replacement.keyId());
        assertThat(restarted.currentKey("school-b").keyId()).isEqualTo(defaultKey.keyId());
        assertThat(restarted.currentKey().keyId()).isEqualTo(defaultKey.keyId());
        assertThat(restarted.findPublicKey(defaultKey.keyId())).isNotNull();
    }

    @Test
    void mergesConcurrentKeyStagingAcrossProviderInstancesSharingThePersistentStore() throws Exception {
        String keyStorePath = directory.resolve("concurrent-access-signing-key.pk8").toString();
        AccessSnapshotSigningProperties properties = new AccessSnapshotSigningProperties(
                "phase7-dev-key-v1", "Ed25519", null, null, keyStorePath, false);
        AccessSnapshotSigningKeyProvider first = new AccessSnapshotSigningKeyProvider(properties);
        AccessSnapshotSigningKeyProvider second = new AccessSnapshotSigningKeyProvider(properties);
        first.currentKey();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<AccessSnapshotSigningKeyProvider.PublicSigningKey> firstStaged = executor.submit(
                    () -> first.prepareNextKey("phase7-dev-key-v2"));
            Future<AccessSnapshotSigningKeyProvider.PublicSigningKey> secondStaged = executor.submit(
                    () -> second.prepareNextKey("phase7-dev-key-v3"));
            firstStaged.get();
            secondStaged.get();
        } finally {
            executor.shutdownNow();
        }

        AccessSnapshotSigningKeyProvider restarted = new AccessSnapshotSigningKeyProvider(properties);
        assertThat(restarted.findPublicKey("phase7-dev-key-v2")).isNotNull();
        assertThat(restarted.findPublicKey("phase7-dev-key-v3")).isNotNull();
    }
}
