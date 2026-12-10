package com.onecard.access.service;

import com.onecard.access.config.AccessSnapshotSigningProperties;
import org.springframework.stereotype.Component;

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
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.FileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

@Component
public class AccessSnapshotSigningKeyProvider {

    private final AccessSnapshotSigningProperties properties;
    private volatile SigningKey signingKey;

    public AccessSnapshotSigningKeyProvider(AccessSnapshotSigningProperties properties) {
        this.properties = properties;
    }

    public SigningKey currentKey() {
        SigningKey current = signingKey;
        if (current != null) return current;
        synchronized (this) {
            if (signingKey == null) signingKey = loadOrGenerate();
            return signingKey;
        }
    }

    private SigningKey loadOrGenerate() {
        String keyId = properties.keyId();
        String algorithm = properties.signatureAlgorithm();
        if (keyId == null || !keyId.matches("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")
                || !"Ed25519".equals(algorithm)) {
            throw new IllegalStateException("A valid Ed25519 snapshot signing key ID and algorithm are required");
        }

        try {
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
            } else if (properties.keyStorePath() != null && !properties.keyStorePath().isBlank()) {
                KeyPair keyPair = readOrCreateKeyStore(Path.of(properties.keyStorePath()), keyId, algorithm);
                privateKey = keyPair.getPrivate();
                publicKey = keyPair.getPublic();
            } else if (properties.allowEphemeralKey()) {
                KeyPairGenerator generator = KeyPairGenerator.getInstance(algorithm);
                KeyPair keyPair = generator.generateKeyPair();
                privateKey = keyPair.getPrivate();
                publicKey = keyPair.getPublic();
            } else {
                throw new IllegalStateException("Snapshot signing private key is not configured");
            }
            verifyPair(privateKey, publicKey);
            return new SigningKey(keyId, algorithm, privateKey, publicKey);
        } catch (IllegalArgumentException | GeneralSecurityException | IOException exception) {
            throw new IllegalStateException("Configured snapshot signing private key is invalid", exception);
        }
    }

    private static KeyPair readOrCreateKeyStore(Path path, String keyId, String algorithm)
            throws IOException, GeneralSecurityException {
        if (Files.exists(path)) return readKeyStore(path, keyId, algorithm);
        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        KeyPairGenerator generator = KeyPairGenerator.getInstance(algorithm);
        KeyPair generated = generator.generateKeyPair();
        String contents = keyId + "\n" + algorithm + "\n"
                + Base64.getEncoder().encodeToString(generated.getPrivate().getEncoded()) + "\n"
                + Base64.getEncoder().encodeToString(generated.getPublic().getEncoded()) + "\n";
        try {
            writeNewKeyStore(path, contents);
            return generated;
        } catch (FileAlreadyExistsException concurrentCreation) {
            return readKeyStore(path, keyId, algorithm);
        }
    }

    private static void writeNewKeyStore(Path path, String contents) throws IOException {
        Set<PosixFilePermission> permissions = PosixFilePermissions.fromString("rw-------");
        try {
            Files.createFile(path, PosixFilePermissions.asFileAttribute(permissions));
        } catch (UnsupportedOperationException unsupportedPosixPermissions) {
            Files.createFile(path);
            FileAttributeView attributeView = Files.getFileAttributeView(path, AclFileAttributeView.class);
            if (!(attributeView instanceof AclFileAttributeView aclView)) {
                Files.deleteIfExists(path);
                throw new IOException("Snapshot signing key storage does not support owner-only permissions");
            }
            AclEntry ownerEntry = AclEntry.newBuilder()
                    .setType(AclEntryType.ALLOW)
                    .setPrincipal(aclView.getOwner())
                    .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                    .build();
            aclView.setAcl(List.of(ownerEntry));
        }
        Files.writeString(path, contents, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
    }

    private static KeyPair readKeyStore(Path path, String keyId, String algorithm)
            throws IOException, GeneralSecurityException {
        String[] lines = Files.readString(path).strip().split("\\R", -1);
        if (lines.length != 4 || !keyId.equals(lines[0]) || !algorithm.equals(lines[1])) {
            throw new IllegalStateException("Snapshot signing key store metadata does not match configuration");
        }
        KeyFactory keyFactory = KeyFactory.getInstance(algorithm);
        PrivateKey privateKey = keyFactory.generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(lines[2])));
        PublicKey publicKey = keyFactory.generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(lines[3])));
        verifyPair(privateKey, publicKey);
        return new KeyPair(publicKey, privateKey);
    }

    private static void verifyPair(PrivateKey privateKey, PublicKey publicKey) throws GeneralSecurityException {
        byte[] challenge = "onecard-access-snapshot-key-check-v1".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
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

    public record SigningKey(String keyId, String algorithm, PrivateKey privateKey, PublicKey publicKey) {
    }
}
