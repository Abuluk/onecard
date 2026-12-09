package com.onecard.access.service;

import com.onecard.access.api.dto.AccessSnapshotGrantDTO;
import com.onecard.access.api.dto.AccessSnapshotPayloadDTO;
import com.onecard.access.api.dto.SignedAccessSnapshotVO;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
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

class AccessPermissionDecisionServiceTest {

    private static final ValidatorFactory VALIDATOR_FACTORY = Validation.buildDefaultValidatorFactory();
    private static final Validator VALIDATOR = VALIDATOR_FACTORY.getValidator();

    private final AccessSnapshotCryptography cryptography = new AccessSnapshotCryptography(JsonMapper.builder().build());

    @AfterAll
    static void closeValidatorFactory() {
        VALIDATOR_FACTORY.close();
    }

    @Test
    void grantsAtThePermissionStartTimeFromTheServiceClock() throws Exception {
        var decision = evaluate("school-personnel-master", "subject-1", "grant-1",
                Instant.parse("2026-12-08T11:00:00Z"), snapshot(
                        Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T12:00:00Z"),
                        List.of(grant("school-personnel-master", "subject-1",
                                Instant.parse("2026-12-08T11:00:00Z"), Instant.parse("2026-12-08T12:00:00Z")))));

        assertThat(decision).isEqualTo(AccessPermissionDecisionService.Decision.GRANTED);
    }

    @Test
    void deniesAtThePermissionEndTime() throws Exception {
        var decision = evaluate("school-personnel-master", "subject-1", "grant-1",
                Instant.parse("2026-12-08T12:00:00Z"), snapshot(
                        Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T13:00:00Z"),
                        List.of(grant("school-personnel-master", "subject-1",
                                Instant.parse("2026-12-08T11:00:00Z"), Instant.parse("2026-12-08T12:00:00Z")))));

        assertThat(decision).isEqualTo(AccessPermissionDecisionService.Decision.DENIED);
    }

    @Test
    void deniesWhenTheSourceSystemDoesNotMatchTheSnapshotGrant() throws Exception {
        var decision = evaluate("other-source", "subject-1", "grant-1", Instant.parse("2026-12-08T11:00:00Z"),
                snapshot(Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T12:00:00Z"),
                        List.of(grant("school-personnel-master", "subject-1",
                                Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T12:00:00Z")))));

        assertThat(decision).isEqualTo(AccessPermissionDecisionService.Decision.DENIED);
    }

    @Test
    void deniesWhenThePermissionReferenceDoesNotMatchTheSnapshotGrant() throws Exception {
        var decision = evaluate("school-personnel-master", "subject-1", "different-permission",
                Instant.parse("2026-12-08T11:00:00Z"), snapshot(
                        Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T12:00:00Z"),
                        List.of(grant("school-personnel-master", "subject-1",
                                Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T12:00:00Z")))));

        assertThat(decision).isEqualTo(AccessPermissionDecisionService.Decision.DENIED);
    }

    @Test
    void reportsASnapshotThatIsNotYetValid() throws Exception {
        var decision = evaluate("school-personnel-master", "subject-1", "grant-1",
                Instant.parse("2026-12-08T09:59:59Z"), snapshot(
                        Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T12:00:00Z"),
                        List.of(grant("school-personnel-master", "subject-1",
                                Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T12:00:00Z")))));

        assertThat(decision).isEqualTo(AccessPermissionDecisionService.Decision.SNAPSHOT_NOT_YET_VALID);
    }

    @Test
    void reportsAnExpiredSnapshotUsingTheServiceClock() throws Exception {
        var decision = evaluate("school-personnel-master", "subject-1", "grant-1",
                Instant.parse("2026-12-08T12:00:00Z"), snapshot(
                        Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T12:00:00Z"),
                        List.of(grant("school-personnel-master", "subject-1",
                                Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T12:00:00Z")))));

        assertThat(decision).isEqualTo(AccessPermissionDecisionService.Decision.SNAPSHOT_EXPIRED);
    }

    @Test
    void reportsAScopeMismatchBeforeCheckingThePerson() throws Exception {
        var snapshot = new AccessSnapshotPayloadDTO(UUID.randomUUID(), "school-a", "north-gate", 1,
                Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T12:00:00Z"), List.of());

        var decision = evaluate(snapshot, "school-a", "south-gate", "school-personnel-master", "subject-1",
                "grant-1", Instant.parse("2026-12-08T11:00:00Z"));

        assertThat(decision).isEqualTo(AccessPermissionDecisionService.Decision.SCOPE_MISMATCH);
    }

    @Test
    void rejectsAnUnverifiedSnapshotBeforeEvaluatingItsGrants() throws Exception {
        var snapshot = snapshot(Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T12:00:00Z"),
                List.of(grant("school-personnel-master", "subject-1",
                        Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T12:00:00Z"))));
        KeyPair keyPair = keyPair();
        SignedAccessSnapshotVO signed = cryptography.sign(snapshot, "test-key", "Ed25519", keyPair.getPrivate());
        SignedAccessSnapshotVO tampered = new SignedAccessSnapshotVO(snapshot, signed.digestAlgorithm(),
                signed.contentDigest(), signed.keyId(), signed.signatureAlgorithm(), "invalid-signature");

        var decision = evaluate(tampered, keyPair.getPublic(), "school-a", "north-gate",
                "school-personnel-master", "subject-1", "grant-1", Instant.parse("2026-12-08T11:00:00Z"));

        assertThat(decision).isEqualTo(AccessPermissionDecisionService.Decision.INVALID_SIGNATURE);
    }

    @Test
    void rejectsASignedSnapshotWithInvalidContractFields() throws Exception {
        var invalidSnapshot = new AccessSnapshotPayloadDTO(UUID.randomUUID(), null, "north-gate", 1,
                Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T10:00:00Z"), List.of());
        KeyPair keyPair = keyPair();
        SignedAccessSnapshotVO signed = cryptography.sign(invalidSnapshot, "test-key", "Ed25519",
                keyPair.getPrivate());

        var decision = evaluate(signed, keyPair.getPublic(), "school-a", "north-gate",
                "school-personnel-master", "subject-1", "grant-1", Instant.parse("2026-12-08T10:00:00Z"));

        assertThat(decision).isEqualTo(AccessPermissionDecisionService.Decision.INVALID_SNAPSHOT);
    }

    @Test
    void rejectsASnapshotWithoutAGrantCollection() {
        var snapshot = new AccessSnapshotPayloadDTO(UUID.randomUUID(), "school-a", "north-gate", 1,
                Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T12:00:00Z"), null);
        SignedAccessSnapshotVO signed = unsignedEnvelope(snapshot);

        var decision = evaluate(signed, null, "school-a", "north-gate", "school-personnel-master", "subject-1",
                "grant-1", Instant.parse("2026-12-08T11:00:00Z"));

        assertThat(decision).isEqualTo(AccessPermissionDecisionService.Decision.INVALID_SNAPSHOT);
    }

    @Test
    void rejectsInvalidFieldsInNestedGrants() {
        var invalidGrant = new AccessSnapshotGrantDTO(null, 1, "subject-1", "grant-1",
                Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T12:00:00Z"));
        var snapshot = snapshot(Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T12:00:00Z"),
                List.of(invalidGrant));
        SignedAccessSnapshotVO signed = unsignedEnvelope(snapshot);

        var decision = evaluate(signed, null, "school-a", "north-gate", "school-personnel-master", "subject-1",
                "grant-1", Instant.parse("2026-12-08T11:00:00Z"));

        assertThat(decision).isEqualTo(AccessPermissionDecisionService.Decision.INVALID_SNAPSHOT);
    }

    @Test
    void rejectsMissingDecisionIdentityFields() throws Exception {
        var snapshot = snapshot(Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T12:00:00Z"),
                List.of(grant("school-personnel-master", "subject-1",
                        Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T12:00:00Z"))));
        KeyPair keyPair = keyPair();
        SignedAccessSnapshotVO signed = cryptography.sign(snapshot, "test-key", "Ed25519", keyPair.getPrivate());

        var decision = evaluate(signed, keyPair.getPublic(), "school-a", "north-gate",
                "school-personnel-master", " ", "grant-1", Instant.parse("2026-12-08T11:00:00Z"));

        assertThat(decision).isEqualTo(AccessPermissionDecisionService.Decision.INVALID_REQUEST);
    }

    private AccessPermissionDecisionService.Decision evaluate(String sourceSystem, String subjectRef,
            String permissionRef, Instant now, AccessSnapshotPayloadDTO snapshot) throws Exception {
        KeyPair keyPair = keyPair();
        SignedAccessSnapshotVO signed = cryptography.sign(snapshot, "test-key", "Ed25519", keyPair.getPrivate());
        return evaluate(signed, keyPair.getPublic(), snapshot.tenantId(), snapshot.scopeRef(), sourceSystem, subjectRef,
                permissionRef, now);
    }

    private AccessPermissionDecisionService.Decision evaluate(AccessSnapshotPayloadDTO snapshot, String tenantId,
            String scopeRef, String sourceSystem, String subjectRef, String permissionRef, Instant now)
            throws Exception {
        KeyPair keyPair = keyPair();
        SignedAccessSnapshotVO signed = cryptography.sign(snapshot, "test-key", "Ed25519", keyPair.getPrivate());
        return evaluate(signed, keyPair.getPublic(), tenantId, scopeRef, sourceSystem, subjectRef, permissionRef, now);
    }

    private AccessPermissionDecisionService.Decision evaluate(SignedAccessSnapshotVO signed, java.security.PublicKey key,
            String tenantId, String scopeRef, String sourceSystem, String subjectRef, String permissionRef, Instant now) {
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        AccessSnapshotFreshnessService freshnessService = new AccessSnapshotFreshnessService(clock);
        AccessPermissionDecisionService service = new AccessPermissionDecisionService(clock, freshnessService,
                cryptography, VALIDATOR);
        return service.evaluate(signed, tenantId, scopeRef, sourceSystem, subjectRef, permissionRef,
                "test-key", "Ed25519", key);
    }

    private static SignedAccessSnapshotVO unsignedEnvelope(AccessSnapshotPayloadDTO payload) {
        return new SignedAccessSnapshotVO(payload, "SHA-256", "a".repeat(64), "test-key", "Ed25519", "a");
    }

    private static KeyPair keyPair() throws Exception {
        return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    }

    private static AccessSnapshotPayloadDTO snapshot(Instant issuedAt, Instant expiresAt,
            List<AccessSnapshotGrantDTO> grants) {
        return new AccessSnapshotPayloadDTO(UUID.randomUUID(), "school-a", "north-gate", 1, issuedAt, expiresAt,
                grants);
    }

    private static AccessSnapshotGrantDTO grant(String sourceSystem, String subjectRef, Instant validFrom,
            Instant validUntil) {
        return new AccessSnapshotGrantDTO(sourceSystem, 1, subjectRef, "grant-1", validFrom, validUntil);
    }
}
