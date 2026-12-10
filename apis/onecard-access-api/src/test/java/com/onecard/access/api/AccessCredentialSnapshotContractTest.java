package com.onecard.access.api;

import com.onecard.access.api.dto.AccessCredentialSnapshotEntryDTO;
import com.onecard.access.api.dto.AccessCredentialSnapshotPayloadDTO;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AccessCredentialSnapshotContractTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void ordersCredentialReferencesAndKeepsUseAndRevocationMarkersSeparate() {
        var cardCredential = credential("card-ref", "card", false, false, null, null);
        var temporaryQr = credential("qr-ref", "qr", true, true,
                Instant.parse("2026-12-09T12:00:00Z"), null);
        AccessCredentialSnapshotPayloadDTO snapshot = snapshot(List.of(temporaryQr, cardCredential));

        assertThat(snapshot.credentials()).containsExactly(cardCredential, temporaryQr);
        assertThat(snapshot.credentials().get(1).usedAt()).isNotNull();
        assertThat(snapshot.credentials().get(1).revokedAt()).isNull();
        assertThat(validator.validate(snapshot)).isEmpty();
    }

    @Test
    void rejectsDuplicateCredentialReferencesInOneSnapshot() {
        var first = credential("same-ref", "card", false, false, null, null);
        var second = credential("same-ref", "qr", true, true, null, null);

        assertThat(validator.validate(snapshot(List.of(first, second)))).anySatisfy(violation ->
                assertThat(violation.getMessage()).contains("duplicate credential references"));
    }

    @Test
    void rejectsTemporaryCredentialsWithoutCompleteSingleUseState() {
        Instant issuedAt = Instant.parse("2026-12-10T00:00:00Z");
        var temporaryWithoutUseState = new AccessCredentialSnapshotEntryDTO("temporary-ref", "person-ref", "QR",
                true, true, false, issuedAt, issuedAt.plusSeconds(3600), null, null);

        assertThat(validator.validate(snapshot(List.of(temporaryWithoutUseState)))).anySatisfy(violation ->
                assertThat(violation.getMessage()).contains("known lifecycle state"));
    }

    private static AccessCredentialSnapshotPayloadDTO snapshot(List<AccessCredentialSnapshotEntryDTO> credentials) {
        return new AccessCredentialSnapshotPayloadDTO(UUID.randomUUID(), "school-a", "north-campus", 3,
                Instant.parse("2026-12-10T00:00:00Z"), Instant.parse("2026-12-11T00:00:00Z"), credentials);
    }

    private static AccessCredentialSnapshotEntryDTO credential(String credentialRef, String type,
            boolean temporary, boolean singleUse, Instant usedAt, Instant revokedAt) {
        return new AccessCredentialSnapshotEntryDTO(credentialRef, "person-ref", type, temporary, singleUse,
                true, Instant.parse("2026-12-09T00:00:00Z"),
                Instant.parse("2026-12-10T12:00:00Z"), usedAt, revokedAt);
    }
}
