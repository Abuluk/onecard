package com.onecard.access.service;

import com.onecard.access.api.dto.AccessSnapshotGrantDTO;
import com.onecard.access.api.dto.AccessSnapshotPayloadDTO;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccessSnapshotCryptographyTest {

    private final AccessSnapshotCryptography cryptography = new AccessSnapshotCryptography(
            JsonMapper.builder().build());

    @Test
    void signsAndVerifiesTheCanonicalSnapshotWithTheTrustedKeyMetadata() throws Exception {
        KeyPair keyPair = keyPair();
        var snapshot = snapshot(List.of(grant("subject-1", "permission-1")));

        var signed = cryptography.sign(snapshot, "access-signing-v2", "Ed25519", keyPair.getPrivate());

        assertThat(cryptography.verify(signed, "access-signing-v2", "Ed25519", keyPair.getPublic())).isTrue();
        assertThat(signed.contentDigest()).matches("^[a-f0-9]{64}$");
    }

    @Test
    void producesStableSignaturesForTheSameSnapshot() throws Exception {
        KeyPair keyPair = keyPair();
        var snapshot = snapshot(List.of(grant("subject-1", "permission-1")));

        var first = cryptography.sign(snapshot, "access-signing-v2", "Ed25519", keyPair.getPrivate());
        var second = cryptography.sign(snapshot, "access-signing-v2", "Ed25519", keyPair.getPrivate());

        assertThat(second.contentDigest()).isEqualTo(first.contentDigest());
        assertThat(second.signature()).isEqualTo(first.signature());
    }

    @Test
    void signsGrantCollectionsIndependentOfTheirInputOrder() throws Exception {
        KeyPair keyPair = keyPair();
        var firstGrant = grant("subject-1", "permission-1");
        var secondGrant = grant("subject-2", "permission-2");

        var first = cryptography.sign(snapshot(List.of(firstGrant, secondGrant)), "access-signing-v2", "Ed25519",
                keyPair.getPrivate());
        var second = cryptography.sign(snapshot(List.of(secondGrant, firstGrant)), "access-signing-v2", "Ed25519",
                keyPair.getPrivate());

        assertThat(second.contentDigest()).isEqualTo(first.contentDigest());
        assertThat(second.signature()).isEqualTo(first.signature());
    }

    @Test
    void sortsTiedGrantsByTheirSourceRevision() throws Exception {
        KeyPair keyPair = keyPair();
        Instant validFrom = Instant.parse("2026-12-08T10:00:00Z");
        Instant validUntil = Instant.parse("2026-12-09T10:00:00Z");
        var olderGrant = new AccessSnapshotGrantDTO("school-personnel-master", 16, "subject-1", "permission-1",
                validFrom, validUntil);
        var newerGrant = new AccessSnapshotGrantDTO("school-personnel-master", 17, "subject-1", "permission-1",
                validFrom, validUntil);

        var olderFirst = cryptography.sign(snapshot(List.of(olderGrant, newerGrant)), "access-signing-v2",
                "Ed25519", keyPair.getPrivate());
        var newerFirst = cryptography.sign(snapshot(List.of(newerGrant, olderGrant)), "access-signing-v2",
                "Ed25519", keyPair.getPrivate());

        assertThat(newerFirst.contentDigest()).isEqualTo(olderFirst.contentDigest());
        assertThat(newerFirst.signature()).isEqualTo(olderFirst.signature());
    }

    @Test
    void rejectsVerificationWithAnUnexpectedKeyIdOrAlgorithm() throws Exception {
        KeyPair keyPair = keyPair();
        var signed = cryptography.sign(snapshot(List.of()), "access-signing-v2", "Ed25519", keyPair.getPrivate());

        assertThat(cryptography.verify(signed, "retired-key", "Ed25519", keyPair.getPublic())).isFalse();
        assertThat(cryptography.verify(signed, "access-signing-v2", "SHA256withRSA", keyPair.getPublic()))
                .isFalse();
    }

    @Test
    void verifiesBothKeysDuringAnOverlapAndRejectsTheRetiredKeyAfterward() throws Exception {
        KeyPair oldKeyPair = keyPair();
        KeyPair newKeyPair = keyPair();
        var snapshot = snapshot(List.of());
        var oldSignature = cryptography.sign(snapshot, "access-signing-v1", "Ed25519", oldKeyPair.getPrivate());
        var newSignature = cryptography.sign(snapshot, "access-signing-v2", "Ed25519", newKeyPair.getPrivate());

        assertThat(cryptography.verify(oldSignature, "access-signing-v1", "Ed25519", oldKeyPair.getPublic()))
                .isTrue();
        assertThat(cryptography.verify(newSignature, "access-signing-v2", "Ed25519", newKeyPair.getPublic()))
                .isTrue();
        assertThat(cryptography.verify(oldSignature, "access-signing-v2", "Ed25519", newKeyPair.getPublic()))
                .isFalse();
    }

    @Test
    void rejectsMalformedSignatureMetadataAndKeyIdentifiers() throws Exception {
        KeyPair keyPair = keyPair();
        var signed = cryptography.sign(snapshot(List.of()), "access-signing-v2", "Ed25519", keyPair.getPrivate());
        var missingDigest = new com.onecard.access.api.dto.SignedAccessSnapshotVO(signed.payload(),
                signed.digestAlgorithm(), null, signed.keyId(), signed.signatureAlgorithm(), signed.signature());

        assertThat(cryptography.verify(missingDigest, "access-signing-v2", "Ed25519", keyPair.getPublic()))
                .isFalse();
        assertThatThrownBy(() -> cryptography.sign(snapshot(List.of()), "access-key\nforged", "Ed25519",
                keyPair.getPrivate()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("key ID and algorithm");
    }

    @Test
    void rejectsTamperedSnapshotContentAndSignature() throws Exception {
        KeyPair keyPair = keyPair();
        var signed = cryptography.sign(snapshot(List.of()), "access-signing-v2", "Ed25519", keyPair.getPrivate());
        var alteredPayload = snapshot(List.of(grant("subject-2", "permission-2")));
        byte[] alteredSignatureBytes = Base64.getUrlDecoder().decode(signed.signature());
        alteredSignatureBytes[0] ^= 1;
        var alteredSignature = new com.onecard.access.api.dto.SignedAccessSnapshotVO(signed.payload(),
                signed.digestAlgorithm(), signed.contentDigest(), signed.keyId(), signed.signatureAlgorithm(),
                Base64.getUrlEncoder().withoutPadding().encodeToString(alteredSignatureBytes));

        assertThat(cryptography.verify(new com.onecard.access.api.dto.SignedAccessSnapshotVO(alteredPayload,
                signed.digestAlgorithm(), signed.contentDigest(), signed.keyId(), signed.signatureAlgorithm(),
                signed.signature()), "access-signing-v2", "Ed25519", keyPair.getPublic())).isFalse();
        assertThat(cryptography.verify(alteredSignature, "access-signing-v2", "Ed25519", keyPair.getPublic()))
                .isFalse();
    }

    private static KeyPair keyPair() throws Exception {
        return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    }

    private static AccessSnapshotPayloadDTO snapshot(List<AccessSnapshotGrantDTO> grants) {
        return new AccessSnapshotPayloadDTO(UUID.fromString("11111111-1111-1111-1111-111111111111"), "school-a",
                "north-gate", 3, Instant.parse("2026-12-08T10:00:00Z"),
                Instant.parse("2026-12-09T10:00:00Z"), grants);
    }

    private static AccessSnapshotGrantDTO grant(String subjectRef, String permissionRef) {
        return new AccessSnapshotGrantDTO("school-personnel-master", 17, subjectRef, permissionRef,
                Instant.parse("2026-12-08T10:00:00Z"),
                Instant.parse("2026-12-09T10:00:00Z"));
    }
}
