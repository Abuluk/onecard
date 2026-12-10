package com.onecard.access.service;

import com.onecard.access.api.dto.AccessCredentialSnapshotEntryDTO;
import com.onecard.access.api.dto.SignedAccessCredentialSnapshotVO;
import org.springframework.stereotype.Service;

import java.security.PublicKey;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

@Service
public final class AccessCredentialDecisionService {

    private final AccessSnapshotCryptography cryptography;
    private final Clock clock;

    public AccessCredentialDecisionService(AccessSnapshotCryptography cryptography, Clock clock) {
        this.cryptography = Objects.requireNonNull(cryptography);
        this.clock = Objects.requireNonNull(clock);
    }

    public Decision evaluate(SignedAccessCredentialSnapshotVO signedSnapshot, String trustedKeyId,
            String trustedAlgorithm, PublicKey trustedPublicKey, String tenantId, String scopeRef,
            String credentialRef, String subjectRef) {
        if (!cryptography.verify(signedSnapshot, trustedKeyId, trustedAlgorithm, trustedPublicKey)) {
            return Decision.INVALID_SIGNATURE;
        }
        var snapshot = signedSnapshot.payload();
        if (!snapshot.tenantId().equals(tenantId) || !snapshot.scopeRef().equals(scopeRef)) {
            return Decision.SCOPE_MISMATCH;
        }

        Instant now = clock.instant();
        if (now.isBefore(snapshot.issuedAt())) return Decision.SNAPSHOT_NOT_YET_VALID;
        if (!now.isBefore(snapshot.expiresAt())) return Decision.SNAPSHOT_EXPIRED;

        AccessCredentialSnapshotEntryDTO credential = snapshot.credentials().stream()
                .filter(item -> item.credentialRef().equals(credentialRef)
                        && item.subjectRef().equals(subjectRef))
                .findFirst().orElse(null);
        if (credential == null) return Decision.CREDENTIAL_NOT_FOUND;
        if (credential.temporary() && (!credential.singleUse() || !credential.lifecycleStateKnown())) {
            return Decision.CREDENTIAL_STATE_UNKNOWN;
        }
        if (now.isBefore(credential.validFrom())) return Decision.CREDENTIAL_NOT_YET_VALID;
        if (!now.isBefore(credential.validUntil())) return Decision.CREDENTIAL_EXPIRED;
        if (credential.revokedAt() != null && !now.isBefore(credential.revokedAt())) {
            return Decision.CREDENTIAL_REVOKED;
        }
        if (credential.singleUse() && credential.usedAt() != null) return Decision.CREDENTIAL_ALREADY_USED;
        return Decision.VALID;
    }

    public enum Decision {
        VALID,
        INVALID_SIGNATURE,
        SCOPE_MISMATCH,
        SNAPSHOT_NOT_YET_VALID,
        SNAPSHOT_EXPIRED,
        CREDENTIAL_NOT_FOUND,
        CREDENTIAL_NOT_YET_VALID,
        CREDENTIAL_EXPIRED,
        CREDENTIAL_REVOKED,
        CREDENTIAL_ALREADY_USED,
        CREDENTIAL_STATE_UNKNOWN
    }
}
