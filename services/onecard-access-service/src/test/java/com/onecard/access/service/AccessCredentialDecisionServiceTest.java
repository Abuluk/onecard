package com.onecard.access.service;

import com.onecard.access.api.dto.AccessCredentialSnapshotEntryDTO;
import com.onecard.access.api.dto.AccessCredentialSnapshotPayloadDTO;
import com.onecard.access.api.dto.SignedAccessCredentialSnapshotVO;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AccessCredentialDecisionServiceTest {

    private final AccessSnapshotCryptography cryptography = new AccessSnapshotCryptography(JsonMapper.builder().build());
    private final Instant now = Instant.parse("2026-12-10T10:00:00Z");
    private final Clock clock = Clock.fixed(now, ZoneOffset.UTC);
    private final AccessCredentialDecisionService service = new AccessCredentialDecisionService(cryptography, clock);

    @Test
    void acceptsAValidUnusedTemporaryCredentialWithAValidSignature() throws Exception {
        KeyPair keyPair = keyPair();
        var entry = entry(now.minusSeconds(60), now.plusSeconds(60), null, null);
        var signed = sign(keyPair, entry);

        assertThat(evaluate(signed, keyPair)).isEqualTo(AccessCredentialDecisionService.Decision.VALID);
    }

    @Test
    void rejectsExpiredUsedAndRevokedTemporaryCredentialsSeparately() throws Exception {
        KeyPair keyPair = keyPair();

        SignedAccessCredentialSnapshotVO expired = sign(keyPair,
                entry(now.minusSeconds(120), now, null, null));
        SignedAccessCredentialSnapshotVO used = sign(keyPair,
                entry(now.minusSeconds(60), now.plusSeconds(60), now.minusSeconds(1), null));
        SignedAccessCredentialSnapshotVO revoked = sign(keyPair,
                entry(now.minusSeconds(60), now.plusSeconds(60), null, now.minusSeconds(1)));

        assertThat(evaluate(expired, keyPair))
                .isEqualTo(AccessCredentialDecisionService.Decision.CREDENTIAL_EXPIRED);
        assertThat(evaluate(used, keyPair))
                .isEqualTo(AccessCredentialDecisionService.Decision.CREDENTIAL_ALREADY_USED);
        assertThat(evaluate(revoked, keyPair)).isEqualTo(AccessCredentialDecisionService.Decision.CREDENTIAL_REVOKED);
    }

    @Test
    void rejectsWrongSubjectAndTamperedCredentialState() throws Exception {
        KeyPair keyPair = keyPair();
        SignedAccessCredentialSnapshotVO signed = sign(keyPair,
                entry(now.minusSeconds(60), now.plusSeconds(60), null, null));
        var wrongSubject = new AccessCredentialSnapshotEntryDTO("temp-qr-1", "another-person", "QR", true,
                true, true, now.minusSeconds(60), now.plusSeconds(60), null, null);
        var tampered = new AccessCredentialSnapshotPayloadDTO(signed.payload().snapshotId(),
                signed.payload().tenantId(), signed.payload().scopeRef(), signed.payload().version(),
                signed.payload().issuedAt(), signed.payload().expiresAt(), List.of(wrongSubject));
        var unsignedChange = new SignedAccessCredentialSnapshotVO(tampered, signed.digestAlgorithm(),
                signed.contentDigest(), signed.keyId(), signed.signatureAlgorithm(), signed.signature());

        assertThat(evaluate(signed, keyPair, "another-person"))
                .isEqualTo(AccessCredentialDecisionService.Decision.CREDENTIAL_NOT_FOUND);
        assertThat(evaluate(unsignedChange, keyPair))
                .isEqualTo(AccessCredentialDecisionService.Decision.INVALID_SIGNATURE);
    }

    @Test
    void rejectsTemporaryCredentialWhenItsUseStateWasNotConfirmed() throws Exception {
        KeyPair keyPair = keyPair();
        var unknownUseState = new AccessCredentialSnapshotEntryDTO("temp-qr-1", "person-17", "QR", true, true,
                false, now.minusSeconds(60), now.plusSeconds(60), null, null);

        assertThat(evaluate(sign(keyPair, unknownUseState), keyPair))
                .isEqualTo(AccessCredentialDecisionService.Decision.CREDENTIAL_STATE_UNKNOWN);
    }

    private AccessCredentialDecisionService.Decision evaluate(SignedAccessCredentialSnapshotVO signed,
            KeyPair keyPair) {
        return evaluate(signed, keyPair, "person-17");
    }

    private AccessCredentialDecisionService.Decision evaluate(SignedAccessCredentialSnapshotVO signed,
            KeyPair keyPair, String subjectRef) {
        return service.evaluate(signed, "credential-key-1", "Ed25519", keyPair.getPublic(), "school-a",
                "north-campus", "temp-qr-1", subjectRef);
    }

    private SignedAccessCredentialSnapshotVO sign(KeyPair keyPair, AccessCredentialSnapshotEntryDTO entry) {
        return cryptography.sign(snapshot(entry), "credential-key-1", "Ed25519", keyPair.getPrivate());
    }

    private AccessCredentialSnapshotPayloadDTO snapshot(AccessCredentialSnapshotEntryDTO entry) {
        return new AccessCredentialSnapshotPayloadDTO(UUID.randomUUID(), "school-a", "north-campus", 7,
                now.minusSeconds(60), now.plusSeconds(60), List.of(entry));
    }

    private AccessCredentialSnapshotEntryDTO entry(Instant validFrom, Instant validUntil, Instant usedAt,
            Instant revokedAt) {
        return new AccessCredentialSnapshotEntryDTO("temp-qr-1", "person-17", "QR", true, true,
                true, validFrom, validUntil, usedAt, revokedAt);
    }

    private static KeyPair keyPair() throws Exception {
        return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    }
}
