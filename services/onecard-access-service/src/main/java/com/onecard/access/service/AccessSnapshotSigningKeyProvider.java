package com.onecard.access.service;

import com.onecard.access.config.AccessSnapshotSigningProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.FileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Function;
import java.util.function.Supplier;

@Component
public class AccessSnapshotSigningKeyProvider {

    private static final String STORE_HEADER = "ONECARD_ACCESS_SIGNING_KEYSTORE_V3";
    private static final String LEGACY_STORE_HEADER = "ONECARD_ACCESS_SIGNING_KEYSTORE_V2";
    private static final String DEFAULT_TENANT_ID = "__default__";
    private static final Map<Path, ReentrantLock> LOCAL_STORE_LOCKS = new ConcurrentHashMap<>();
    private static final Pattern KEY_ID_PATTERN = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$");

    private final AccessSnapshotSigningProperties properties;
    private final ReentrantReadWriteLock rotationLock = new ReentrantReadWriteLock();
    private Map<String, SigningKey> keys;
    private Map<String, String> tenantActiveKeyIds;
    private String bootstrapKeyId;
    private String defaultActiveKeyId;

    public AccessSnapshotSigningKeyProvider(AccessSnapshotSigningProperties properties) {
        this.properties = properties;
    }

    public SigningKey currentKey() {
        return currentKey(DEFAULT_TENANT_ID);
    }

    public SigningKey currentKey(String tenantId) {
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("Snapshot signing tenant is required");
        }
        return withKeyStoreLock(() -> {
            synchronized (this) {
                refreshStore();
                return keys.get(tenantActiveKeyIds.getOrDefault(tenantId, defaultActiveKeyId));
            }
        });
    }

    public <T> T withCurrentKey(Function<SigningKey, T> operation) {
        return withCurrentKey(DEFAULT_TENANT_ID, operation);
    }

    public <T> T withCurrentKey(String tenantId, Function<SigningKey, T> operation) {
        rotationLock.readLock().lock();
        try {
            return withKeyStoreLock(() -> {
                synchronized (this) {
                    refreshStore();
                    if (tenantId == null || tenantId.isBlank()) {
                        throw new IllegalArgumentException("Snapshot signing tenant is required");
                    }
                    return operation.apply(keys.get(tenantActiveKeyIds.getOrDefault(tenantId, defaultActiveKeyId)));
                }
            });
        } finally {
            rotationLock.readLock().unlock();
        }
    }

    public PublicSigningKey prepareNextKey(String keyId) {
        return withKeyStoreLock(() -> {
            synchronized (this) {
                refreshStore();
                requireDurableKeyStore();
                validateKeyId(keyId);
                if (keys.containsKey(keyId)) {
                    throw new IllegalArgumentException("Snapshot signing key identifier already exists");
                }
                try {
                    KeyPairGenerator generator = KeyPairGenerator.getInstance("Ed25519");
                    KeyPair keyPair = generator.generateKeyPair();
                    SigningKey nextKey = new SigningKey(keyId, "Ed25519", keyPair.getPrivate(), keyPair.getPublic());
                    Map<String, SigningKey> updated = new LinkedHashMap<>(keys);
                    updated.put(keyId, nextKey);
                    persist(updated, defaultActiveKeyId, tenantActiveKeyIds);
                    keys = updated;
                    return publicKey(nextKey);
                } catch (GeneralSecurityException exception) {
                    throw new IllegalStateException("Snapshot signing key generation failed", exception);
                }
            }
        });
    }

    public void activateKey(String keyId) {
        activateKey(DEFAULT_TENANT_ID, keyId);
    }

    public void activateKey(String tenantId, String keyId) {
        rotationLock.writeLock().lock();
        try {
            withKeyStoreLock(() -> {
                synchronized (this) {
                    refreshStore();
                    requireDurableKeyStore();
                    validateTenantId(tenantId);
                    if (!keys.containsKey(keyId)) {
                        throw new IllegalArgumentException("Snapshot signing key is not present in the key store");
                    }
                    if (!keyId.equals(tenantActiveKeyIds.get(tenantId))) {
                        Map<String, String> updatedTenantKeys = new LinkedHashMap<>(tenantActiveKeyIds);
                        updatedTenantKeys.put(tenantId, keyId);
                        persist(keys, defaultActiveKeyId, updatedTenantKeys);
                        tenantActiveKeyIds = updatedTenantKeys;
                    }
                }
                return null;
            });
        } finally {
            rotationLock.writeLock().unlock();
        }
    }

    public void retireKey(String keyId) {
        retireKey(DEFAULT_TENANT_ID, keyId);
    }

    public void retireKey(String tenantId, String keyId) {
        rotationLock.writeLock().lock();
        try {
            withKeyStoreLock(() -> {
                synchronized (this) {
                    refreshStore();
                    requireDurableKeyStore();
                    validateTenantId(tenantId);
                    if (keyId.equals(tenantActiveKeyIds.getOrDefault(tenantId, defaultActiveKeyId))) {
                        throw new IllegalArgumentException("The active snapshot signing key cannot be retired");
                    }
                    if (!keys.containsKey(keyId)) return null;
                    Map<String, SigningKey> updated = new LinkedHashMap<>(keys);
                    boolean stillActive = keyId.equals(defaultActiveKeyId)
                            || tenantActiveKeyIds.containsValue(keyId);
                    if (!stillActive) updated.remove(keyId);
                    persist(updated, defaultActiveKeyId, tenantActiveKeyIds);
                    keys = updated;
                }
                return null;
            });
        } finally {
            rotationLock.writeLock().unlock();
        }
    }

    public PublicSigningKey findPublicKey(String keyId) {
        return withKeyStoreLock(() -> {
            synchronized (this) {
                refreshStore();
                SigningKey key = keys.get(keyId);
                return key == null ? null : publicKey(key);
            }
        });
    }

    private void ensureLoaded() {
        if (keys != null) return;
        String configuredKeyId = properties.keyId();
        String algorithm = properties.signatureAlgorithm();
        validateKeyId(configuredKeyId);
        if (!"Ed25519".equals(algorithm)) {
            throw new IllegalStateException("Snapshot signing algorithm must be Ed25519");
        }
        Path storePath = keyStorePath();
        try {
            if (storePath != null && Files.exists(storePath)) {
                loadStore(storePath, configuredKeyId, algorithm);
                return;
            }
            SigningKey initialKey = loadConfiguredOrGenerate(configuredKeyId, algorithm);
            Map<String, SigningKey> initialKeys = new LinkedHashMap<>();
            initialKeys.put(initialKey.keyId(), initialKey);
            if (storePath != null) {
                if (!createInitialStore(storePath, configuredKeyId, initialKeys, configuredKeyId)) {
                    loadStore(storePath, configuredKeyId, algorithm);
                    return;
                }
            }
            keys = initialKeys;
            tenantActiveKeyIds = new LinkedHashMap<>();
            bootstrapKeyId = configuredKeyId;
            defaultActiveKeyId = configuredKeyId;
        } catch (IllegalArgumentException | GeneralSecurityException | IOException exception) {
            throw new IllegalStateException("Configured snapshot signing private key is invalid", exception);
        }
    }

    private void refreshStore() {
        Path path = keyStorePath();
        if (path == null || !Files.exists(path)) {
            ensureLoaded();
            return;
        }
        try {
            loadStore(path, properties.keyId(), properties.signatureAlgorithm());
        } catch (IOException | GeneralSecurityException exception) {
            throw new IllegalStateException("Snapshot signing key store could not be reloaded", exception);
        }
    }

    private <T> T withKeyStoreLock(Supplier<T> operation) {
        Path storePath = keyStorePath();
        if (storePath == null) {
            synchronized (this) {
                ensureLoaded();
                return operation.get();
            }
        }
        Path lockPath = storePath.toAbsolutePath().normalize().resolveSibling(
                storePath.getFileName().toString() + ".lock");
        ReentrantLock localLock = LOCAL_STORE_LOCKS.computeIfAbsent(lockPath, ignored -> new ReentrantLock());
        localLock.lock();
        try {
            Path parent = lockPath.getParent();
            if (parent != null) Files.createDirectories(parent);
            try (FileChannel lockChannel = FileChannel.open(lockPath, StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE); FileLock ignored = lockChannel.lock()) {
                return operation.get();
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Snapshot signing key store lock is unavailable", exception);
        } finally {
            localLock.unlock();
        }
    }

    private SigningKey loadConfiguredOrGenerate(String keyId, String algorithm)
            throws GeneralSecurityException {
        PrivateKey privateKey;
        PublicKey publicKey;
        if (properties.privateKeyPkcs8Base64() != null && !properties.privateKeyPkcs8Base64().isBlank()) {
            byte[] encodedKey = Base64.getDecoder().decode(properties.privateKeyPkcs8Base64());
            privateKey = KeyFactory.getInstance(algorithm).generatePrivate(new PKCS8EncodedKeySpec(encodedKey));
            if (properties.publicKeyX509Base64() == null || properties.publicKeyX509Base64().isBlank()) {
                throw new IllegalStateException("Snapshot signing public key is not configured");
            }
            byte[] encodedPublicKey = Base64.getDecoder().decode(properties.publicKeyX509Base64());
            publicKey = KeyFactory.getInstance(algorithm).generatePublic(new X509EncodedKeySpec(encodedPublicKey));
        } else if (properties.allowEphemeralKey() || keyStorePath() != null) {
            KeyPairGenerator generator = KeyPairGenerator.getInstance(algorithm);
            KeyPair keyPair = generator.generateKeyPair();
            privateKey = keyPair.getPrivate();
            publicKey = keyPair.getPublic();
        } else {
            throw new IllegalStateException("Snapshot signing private key is not configured");
        }
        verifyPair(privateKey, publicKey);
        return new SigningKey(keyId, algorithm, privateKey, publicKey);
    }

    private void loadStore(Path path, String configuredKeyId, String algorithm)
            throws IOException, GeneralSecurityException {
        List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        if (lines.size() == 4 && !STORE_HEADER.equals(lines.getFirst())
                && !LEGACY_STORE_HEADER.equals(lines.getFirst())) {
            if (!configuredKeyId.equals(lines.getFirst()) || !algorithm.equals(lines.get(1))) {
                throw new IllegalStateException("Snapshot signing key store metadata does not match configuration");
            }
            SigningKey legacyKey = decodeKey(lines.get(0), lines.get(1), lines.get(2), lines.get(3));
            Map<String, SigningKey> legacyKeys = new LinkedHashMap<>();
            legacyKeys.put(legacyKey.keyId(), legacyKey);
            persist(path, configuredKeyId, legacyKeys, configuredKeyId, Map.of());
            keys = legacyKeys;
            tenantActiveKeyIds = new LinkedHashMap<>();
            bootstrapKeyId = configuredKeyId;
            defaultActiveKeyId = configuredKeyId;
            return;
        }
        if (lines.size() >= 5 && LEGACY_STORE_HEADER.equals(lines.getFirst())) {
            if (!configuredKeyId.equals(lines.get(1)) || !lines.get(2).startsWith("active=")) {
                throw new IllegalStateException("Snapshot signing key store metadata does not match configuration");
            }
            String active = lines.get(2).substring("active=".length());
            int keyCount = Integer.parseInt(lines.get(3));
            if (keyCount < 1 || lines.size() != 4 + keyCount) {
                throw new IllegalStateException("Snapshot signing key store is incomplete");
            }
            Map<String, SigningKey> legacyKeys = decodeKeyEntries(lines, 4, keyCount);
            if (!legacyKeys.containsKey(active)) {
                throw new IllegalStateException("Snapshot signing active key is not present in the key store");
            }
            persist(path, configuredKeyId, legacyKeys, active, Map.of());
            keys = legacyKeys;
            tenantActiveKeyIds = new LinkedHashMap<>();
            bootstrapKeyId = configuredKeyId;
            defaultActiveKeyId = active;
            return;
        }
        if (lines.size() < 6 || !STORE_HEADER.equals(lines.getFirst())
                || !configuredKeyId.equals(lines.get(1)) || !lines.get(2).startsWith("defaultActive=")) {
            throw new IllegalStateException("Snapshot signing key store metadata does not match configuration");
        }
        String configuredDefaultKeyId = lines.get(2).substring("defaultActive=".length());
        int tenantCount = Integer.parseInt(lines.get(3));
        int keyCount = Integer.parseInt(lines.get(4));
        if (tenantCount < 0 || keyCount < 1 || lines.size() != 5 + tenantCount + keyCount) {
            throw new IllegalStateException("Snapshot signing key store is incomplete");
        }
        Map<String, String> loadedTenantKeys = new LinkedHashMap<>();
        for (int index = 5; index < 5 + tenantCount; index++) {
            String[] fields = lines.get(index).split("\\t", -1);
            if (fields.length != 2) throw new IllegalStateException("Snapshot signing tenant mapping is invalid");
            validateTenantId(fields[0]);
            if (loadedTenantKeys.putIfAbsent(fields[0], fields[1]) != null) {
                throw new IllegalStateException("Snapshot signing key store has duplicate tenant mappings");
            }
        }
        Map<String, SigningKey> loaded = decodeKeyEntries(lines, 5 + tenantCount, keyCount);
        if (!loaded.containsKey(configuredDefaultKeyId)
                || loadedTenantKeys.values().stream().anyMatch(keyId -> !loaded.containsKey(keyId))) {
            throw new IllegalStateException("Snapshot signing active key is not present in the key store");
        }
        keys = loaded;
        tenantActiveKeyIds = loadedTenantKeys;
        bootstrapKeyId = configuredKeyId;
        defaultActiveKeyId = configuredDefaultKeyId;
    }

    private static Map<String, SigningKey> decodeKeyEntries(List<String> lines, int firstIndex, int keyCount)
            throws GeneralSecurityException {
        Map<String, SigningKey> loaded = new LinkedHashMap<>();
        for (int index = firstIndex; index < firstIndex + keyCount; index++) {
            String[] fields = lines.get(index).split("\\t", -1);
            if (fields.length != 4) throw new IllegalStateException("Snapshot signing key store entry is invalid");
            SigningKey key = decodeKey(fields[0], fields[1], fields[2], fields[3]);
            if (loaded.putIfAbsent(key.keyId(), key) != null) {
                throw new IllegalStateException("Snapshot signing key store has duplicate key identifiers");
            }
        }
        return loaded;
    }

    private static SigningKey decodeKey(String keyId, String algorithm, String privateKey, String publicKey)
            throws GeneralSecurityException {
        validateKeyId(keyId);
        if (!"Ed25519".equals(algorithm)) throw new IllegalArgumentException("Unsupported signing algorithm");
        KeyFactory keyFactory = KeyFactory.getInstance(algorithm);
        PrivateKey privateKeyValue = keyFactory.generatePrivate(
                new PKCS8EncodedKeySpec(Base64.getDecoder().decode(privateKey)));
        PublicKey publicKeyValue = keyFactory.generatePublic(
                new X509EncodedKeySpec(Base64.getDecoder().decode(publicKey)));
        verifyPair(privateKeyValue, publicKeyValue);
        return new SigningKey(keyId, algorithm, privateKeyValue, publicKeyValue);
    }

    private static boolean createInitialStore(Path path, String bootstrapKeyId, Map<String, SigningKey> keys,
            String activeKeyId) throws IOException {
        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        String content = storeContent(bootstrapKeyId, keys, activeKeyId, Map.of());
        try {
            createOwnerOnlyFile(path);
            Files.writeString(path, content, StandardCharsets.UTF_8, StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING);
            return true;
        } catch (FileAlreadyExistsException concurrentCreation) {
            return false;
        }
    }

    private void persist(Map<String, SigningKey> updatedKeys, String updatedDefaultKeyId,
            Map<String, String> updatedTenantKeys) {
        persist(keyStorePath(), bootstrapKeyId == null ? properties.keyId() : bootstrapKeyId,
                updatedKeys, updatedDefaultKeyId, updatedTenantKeys);
    }

    private static void persist(Path path, String bootstrapId, Map<String, SigningKey> updatedKeys,
            String updatedDefaultKeyId, Map<String, String> updatedTenantKeys) {
        if (path == null) throw new IllegalStateException("A persistent snapshot signing key store is required");
        Path parent = path.toAbsolutePath().getParent();
        Path temporary = null;
        try {
            if (parent != null) Files.createDirectories(parent);
            temporary = Files.createTempFile(parent, path.getFileName().toString(), ".tmp");
            setOwnerOnlyPermissions(temporary);
            Files.writeString(temporary, storeContent(bootstrapId, updatedKeys, updatedDefaultKeyId,
                    updatedTenantKeys),
                    StandardCharsets.UTF_8, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException exception) {
            throw new IllegalStateException("Snapshot signing key store requires atomic replacement", exception);
        } catch (IOException exception) {
            throw new IllegalStateException("Snapshot signing key store could not be updated", exception);
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException exception) {
                    throw new IllegalStateException("Snapshot signing key temporary file could not be removed",
                            exception);
                }
            }
        }
    }

    private static String storeContent(String bootstrapId, Map<String, SigningKey> keys, String defaultActiveId,
            Map<String, String> tenantActiveIds) {
        StringBuilder content = new StringBuilder(STORE_HEADER).append('\n').append(bootstrapId).append('\n')
                .append("defaultActive=").append(defaultActiveId).append('\n').append(tenantActiveIds.size())
                .append('\n').append(keys.size()).append('\n');
        tenantActiveIds.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> content
                .append(entry.getKey()).append('\t').append(entry.getValue()).append('\n'));
        for (SigningKey key : keys.values()) {
            content.append(key.keyId()).append('\t').append(key.algorithm()).append('\t')
                    .append(Base64.getEncoder().encodeToString(key.privateKey().getEncoded())).append('\t')
                    .append(Base64.getEncoder().encodeToString(key.publicKey().getEncoded())).append('\n');
        }
        return content.toString();
    }

    private static void createOwnerOnlyFile(Path path) throws IOException {
        try {
            Files.createFile(path, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        } catch (UnsupportedOperationException unsupportedPosixPermissions) {
            Files.createFile(path);
            setOwnerOnlyPermissions(path);
        }
    }

    private static void setOwnerOnlyPermissions(Path path) throws IOException {
        Set<PosixFilePermission> permissions = PosixFilePermissions.fromString("rw-------");
        try {
            Files.setPosixFilePermissions(path, permissions);
        } catch (UnsupportedOperationException unsupportedPosixPermissions) {
            FileAttributeView attributeView = Files.getFileAttributeView(path, AclFileAttributeView.class);
            if (!(attributeView instanceof AclFileAttributeView aclView)) {
                throw new IOException("Snapshot signing key storage does not support owner-only permissions");
            }
            AclEntry ownerEntry = AclEntry.newBuilder().setType(AclEntryType.ALLOW)
                    .setPrincipal(aclView.getOwner()).setPermissions(EnumSet.allOf(AclEntryPermission.class)).build();
            aclView.setAcl(List.of(ownerEntry));
        }
    }

    private static void verifyPair(PrivateKey privateKey, PublicKey publicKey) throws GeneralSecurityException {
        byte[] challenge = "onecard-access-snapshot-key-check-v1".getBytes(StandardCharsets.US_ASCII);
        Signature signature = Signature.getInstance("Ed25519");
        signature.initSign(privateKey);
        signature.update(challenge);
        byte[] signedChallenge = signature.sign();
        signature.initVerify(publicKey);
        signature.update(challenge);
        if (!signature.verify(signedChallenge)) {
            throw new IllegalArgumentException("Snapshot signing private and public keys do not match");
        }
    }

    private static PublicSigningKey publicKey(SigningKey key) {
        return new PublicSigningKey(key.keyId(), key.algorithm(),
                Base64.getEncoder().encodeToString(key.publicKey().getEncoded()));
    }

    private static void validateKeyId(String keyId) {
        if (keyId == null || !KEY_ID_PATTERN.matcher(keyId).matches()) {
            throw new IllegalStateException("A valid Ed25519 snapshot signing key ID is required");
        }
    }

    private static void validateTenantId(String tenantId) {
        if (!DEFAULT_TENANT_ID.equals(tenantId)
                && (tenantId == null || !tenantId.matches("^[A-Za-z0-9][A-Za-z0-9._:-]{0,63}$"))) {
            throw new IllegalArgumentException("Snapshot signing tenant identifier is invalid");
        }
    }

    private Path keyStorePath() {
        return properties.keyStorePath() == null || properties.keyStorePath().isBlank()
                ? null : Path.of(properties.keyStorePath());
    }

    private void requireDurableKeyStore() {
        if (keyStorePath() == null) {
            throw new IllegalStateException("Signing key rotation requires a persistent key store");
        }
    }

    public record SigningKey(String keyId, String algorithm, PrivateKey privateKey, PublicKey publicKey) {
    }

    public record PublicSigningKey(String keyId, String algorithm, String publicKeyX509Base64) {
    }
}
