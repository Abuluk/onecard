package com.onecard.access.service;

import com.onecard.access.api.dto.AccessSnapshotPayloadDTO;
import com.onecard.access.api.dto.AccessSnapshotGrantDTO;
import com.onecard.access.api.dto.AccessCredentialSnapshotPayloadDTO;
import com.onecard.access.api.dto.SignedAccessSnapshotVO;
import com.onecard.access.api.dto.SignedAccessCredentialSnapshotVO;
import com.onecard.access.api.dto.AccessConsumptionSnapshotPayloadDTO;
import com.onecard.access.api.dto.SignedAccessConsumptionSnapshotVO;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.util.Base64;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;

@Service
public final class AccessSnapshotCryptography {

    private static final String DIGEST_ALGORITHM = "SHA-256";
    private static final String KEY_ID_PATTERN = "^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$";
    private static final String SIGNATURE_ALGORITHM_PATTERN = "^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$";
    private final JsonMapper jsonMapper;

    public AccessSnapshotCryptography(JsonMapper jsonMapper) {
        this.jsonMapper = Objects.requireNonNull(jsonMapper);
    }

    public SignedAccessSnapshotVO sign(AccessSnapshotPayloadDTO payload, String keyId, String algorithm,
            PrivateKey privateKey) {
        Objects.requireNonNull(payload);
        Objects.requireNonNull(privateKey);
        if (keyId == null || !keyId.matches(KEY_ID_PATTERN) || algorithm == null
                || !algorithm.matches(SIGNATURE_ALGORITHM_PATTERN)) {
            throw new IllegalArgumentException("Signing key ID and algorithm are required");
        }

        byte[] canonicalPayload = canonicalPayload(payload);
        String contentDigest = sha256(canonicalPayload);
        byte[] signingInput = signingInput(keyId, algorithm, contentDigest, canonicalPayload);
        try {
            Signature signature = Signature.getInstance(algorithm);
            signature.initSign(privateKey);
            signature.update(signingInput);
            String encodedSignature = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(signature.sign());
            return new SignedAccessSnapshotVO(payload, DIGEST_ALGORITHM, contentDigest, keyId, algorithm,
                    encodedSignature);
        } catch (GeneralSecurityException exception) {
            throw new IllegalArgumentException("Snapshot signing failed for the configured key and algorithm",
                    exception);
        }
    }

    public SignedAccessCredentialSnapshotVO sign(AccessCredentialSnapshotPayloadDTO payload, String keyId,
            String algorithm, PrivateKey privateKey) {
        Objects.requireNonNull(payload);
        Objects.requireNonNull(privateKey);
        validateSigningMetadata(keyId, algorithm);
        byte[] canonicalPayload = canonicalCredentialPayload(payload);
        String contentDigest = sha256(canonicalPayload);
        byte[] signingInput = signingInput(keyId, algorithm, contentDigest, canonicalPayload);
        try {
            Signature signature = Signature.getInstance(algorithm);
            signature.initSign(privateKey);
            signature.update(signingInput);
            String encodedSignature = Base64.getUrlEncoder().withoutPadding().encodeToString(signature.sign());
            return new SignedAccessCredentialSnapshotVO(payload, DIGEST_ALGORITHM, contentDigest, keyId, algorithm,
                    encodedSignature);
        } catch (GeneralSecurityException exception) {
            throw new IllegalArgumentException("Credential snapshot signing failed for the configured key and algorithm",
                    exception);
        }
    }

    public SignedAccessConsumptionSnapshotVO sign(AccessConsumptionSnapshotPayloadDTO payload, String keyId,
            String algorithm, PrivateKey privateKey) {
        Objects.requireNonNull(payload);
        Objects.requireNonNull(privateKey);
        validateSigningMetadata(keyId, algorithm);
        byte[] canonicalPayload = canonicalPayload(payload);
        String contentDigest = sha256(canonicalPayload);
        byte[] signingInput = signingInput(keyId, algorithm, contentDigest, canonicalPayload);
        try {
            Signature signature = Signature.getInstance(algorithm);
            signature.initSign(privateKey);
            signature.update(signingInput);
            String encodedSignature = Base64.getUrlEncoder().withoutPadding().encodeToString(signature.sign());
            return new SignedAccessConsumptionSnapshotVO(payload, DIGEST_ALGORITHM, contentDigest, keyId, algorithm,
                    encodedSignature);
        } catch (GeneralSecurityException exception) {
            throw new IllegalArgumentException("Consumption snapshot signing failed for the configured key and algorithm",
                    exception);
        }
    }

    public boolean verify(SignedAccessSnapshotVO signedSnapshot, String trustedKeyId, String trustedAlgorithm,
            PublicKey publicKey) {
        if (signedSnapshot == null || signedSnapshot.payload() == null || publicKey == null
                || trustedKeyId == null || !trustedKeyId.matches(KEY_ID_PATTERN)
                || trustedAlgorithm == null || !trustedAlgorithm.matches(SIGNATURE_ALGORITHM_PATTERN)
                || !Objects.equals(trustedKeyId, signedSnapshot.keyId())
                || !Objects.equals(trustedAlgorithm, signedSnapshot.signatureAlgorithm())
                || !DIGEST_ALGORITHM.equals(signedSnapshot.digestAlgorithm())
                || signedSnapshot.contentDigest() == null
                || !signedSnapshot.contentDigest().matches("^[a-f0-9]{64}$")
                || signedSnapshot.signature() == null
                || !signedSnapshot.signature().matches("^[A-Za-z0-9_-]+$")) {
            return false;
        }

        byte[] canonicalPayload;
        try {
            canonicalPayload = canonicalPayload(signedSnapshot.payload());
        } catch (IllegalArgumentException exception) {
            return false;
        }
        String actualDigest = sha256(canonicalPayload);
        if (!MessageDigest.isEqual(actualDigest.getBytes(StandardCharsets.US_ASCII),
                signedSnapshot.contentDigest().getBytes(StandardCharsets.US_ASCII))) {
            return false;
        }

        try {
            Signature signature = Signature.getInstance(trustedAlgorithm);
            signature.initVerify(publicKey);
            signature.update(signingInput(trustedKeyId, trustedAlgorithm, actualDigest, canonicalPayload));
            return signature.verify(Base64.getUrlDecoder().decode(signedSnapshot.signature()));
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            return false;
        }
    }

    public boolean verify(SignedAccessCredentialSnapshotVO signedSnapshot, String trustedKeyId,
            String trustedAlgorithm, PublicKey publicKey) {
        if (signedSnapshot == null || signedSnapshot.payload() == null || publicKey == null
                || !isTrustedMetadata(signedSnapshot.digestAlgorithm(), signedSnapshot.contentDigest(),
                        signedSnapshot.keyId(), signedSnapshot.signatureAlgorithm(), signedSnapshot.signature(),
                        trustedKeyId, trustedAlgorithm)) {
            return false;
        }

        byte[] canonicalPayload;
        try {
            canonicalPayload = canonicalCredentialPayload(signedSnapshot.payload());
        } catch (IllegalArgumentException exception) {
            return false;
        }
        String actualDigest = sha256(canonicalPayload);
        if (!MessageDigest.isEqual(actualDigest.getBytes(StandardCharsets.US_ASCII),
                signedSnapshot.contentDigest().getBytes(StandardCharsets.US_ASCII))) {
            return false;
        }

        try {
            Signature signature = Signature.getInstance(trustedAlgorithm);
            signature.initVerify(publicKey);
            signature.update(signingInput(trustedKeyId, trustedAlgorithm, actualDigest, canonicalPayload));
            return signature.verify(Base64.getUrlDecoder().decode(signedSnapshot.signature()));
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            return false;
        }
    }

    public boolean verify(SignedAccessConsumptionSnapshotVO signedSnapshot, String trustedKeyId,
            String trustedAlgorithm, PublicKey publicKey) {
        if (signedSnapshot == null || signedSnapshot.payload() == null || publicKey == null
                || !isTrustedMetadata(signedSnapshot.digestAlgorithm(), signedSnapshot.contentDigest(),
                        signedSnapshot.keyId(), signedSnapshot.signatureAlgorithm(), signedSnapshot.signature(),
                        trustedKeyId, trustedAlgorithm)) {
            return false;
        }
        byte[] canonicalPayload;
        try {
            canonicalPayload = canonicalPayload(signedSnapshot.payload());
        } catch (IllegalArgumentException exception) {
            return false;
        }
        String actualDigest = sha256(canonicalPayload);
        if (!MessageDigest.isEqual(actualDigest.getBytes(StandardCharsets.US_ASCII),
                signedSnapshot.contentDigest().getBytes(StandardCharsets.US_ASCII))) {
            return false;
        }
        try {
            Signature signature = Signature.getInstance(trustedAlgorithm);
            signature.initVerify(publicKey);
            signature.update(signingInput(trustedKeyId, trustedAlgorithm, actualDigest, canonicalPayload));
            return signature.verify(Base64.getUrlDecoder().decode(signedSnapshot.signature()));
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            return false;
        }
    }

    private byte[] canonicalPayload(AccessSnapshotPayloadDTO payload) {
        try {
            List<AccessSnapshotGrantDTO> orderedGrants = payload.grants().stream()
                    .sorted(Comparator.comparing(AccessSnapshotGrantDTO::sourceSystem)
                            .thenComparing(AccessSnapshotGrantDTO::subjectRef)
                            .thenComparing(AccessSnapshotGrantDTO::permissionRef)
                            .thenComparing(AccessSnapshotGrantDTO::validFrom)
                            .thenComparing(AccessSnapshotGrantDTO::validUntil)
                            .thenComparingLong(AccessSnapshotGrantDTO::sourceRevision))
                    .toList();
            AccessSnapshotPayloadDTO orderedPayload = new AccessSnapshotPayloadDTO(payload.snapshotId(),
                    payload.tenantId(), payload.scopeRef(), payload.version(), payload.issuedAt(), payload.expiresAt(),
                    orderedGrants);
            JsonNode tree = jsonMapper.readTree(jsonMapper.writeValueAsBytes(orderedPayload));
            return jsonMapper.writeValueAsBytes(canonicalize(tree));
        } catch (Exception exception) {
            throw new IllegalArgumentException("Snapshot payload cannot be canonicalized", exception);
        }
    }

    private byte[] canonicalCredentialPayload(AccessCredentialSnapshotPayloadDTO payload) {
        try {
            JsonNode tree = jsonMapper.readTree(jsonMapper.writeValueAsBytes(payload));
            return jsonMapper.writeValueAsBytes(canonicalize(tree));
        } catch (Exception exception) {
            throw new IllegalArgumentException("Credential snapshot payload cannot be canonicalized", exception);
        }
    }

    private byte[] canonicalPayload(AccessConsumptionSnapshotPayloadDTO payload) {
        try {
            JsonNode tree = jsonMapper.readTree(jsonMapper.writeValueAsBytes(payload));
            return jsonMapper.writeValueAsBytes(canonicalize(tree));
        } catch (Exception exception) {
            throw new IllegalArgumentException("Consumption snapshot payload cannot be canonicalized", exception);
        }
    }

    private static void validateSigningMetadata(String keyId, String algorithm) {
        if (keyId == null || !keyId.matches(KEY_ID_PATTERN) || algorithm == null
                || !algorithm.matches(SIGNATURE_ALGORITHM_PATTERN)) {
            throw new IllegalArgumentException("Signing key ID and algorithm are required");
        }
    }

    private boolean isTrustedMetadata(String digestAlgorithm, String contentDigest, String keyId,
            String signatureAlgorithm, String signatureValue, String trustedKeyId, String trustedAlgorithm) {
        return trustedKeyId != null && trustedKeyId.matches(KEY_ID_PATTERN)
                && trustedAlgorithm != null && trustedAlgorithm.matches(SIGNATURE_ALGORITHM_PATTERN)
                && Objects.equals(trustedKeyId, keyId)
                && Objects.equals(trustedAlgorithm, signatureAlgorithm)
                && DIGEST_ALGORITHM.equals(digestAlgorithm)
                && contentDigest != null && contentDigest.matches("^[a-f0-9]{64}$")
                && signatureValue != null && signatureValue.matches("^[A-Za-z0-9_-]+$");
    }

    private JsonNode canonicalize(JsonNode value) {
        if (value.isObject()) {
            ObjectNode sorted = jsonMapper.createObjectNode();
            TreeSet<String> fieldNames = new TreeSet<>();
            for (Map.Entry<String, JsonNode> field : value.properties()) {
                fieldNames.add(field.getKey());
            }
            for (String fieldName : fieldNames) {
                sorted.set(fieldName, canonicalize(value.get(fieldName)));
            }
            return sorted;
        }
        if (value.isArray()) {
            ArrayNode items = jsonMapper.createArrayNode();
            value.forEach(item -> items.add(canonicalize(item)));
            return items;
        }
        return value;
    }

    private static byte[] signingInput(String keyId, String algorithm, String contentDigest,
            byte[] canonicalPayload) {
        byte[] metadata = (DIGEST_ALGORITHM + "\n" + keyId + "\n" + algorithm + "\n" + contentDigest + "\n")
                .getBytes(StandardCharsets.UTF_8);
        byte[] signingInput = new byte[metadata.length + canonicalPayload.length];
        System.arraycopy(metadata, 0, signingInput, 0, metadata.length);
        System.arraycopy(canonicalPayload, 0, signingInput, metadata.length, canonicalPayload.length);
        return signingInput;
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance(DIGEST_ALGORITHM).digest(content));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Snapshot digest algorithm is unavailable", exception);
        }
    }
}
