package com.onecard.access.service;

import com.onecard.access.api.dto.AccessSnapshotGrantDTO;
import com.onecard.access.api.dto.AccessSnapshotPayloadDTO;
import com.onecard.access.api.dto.SignedAccessSnapshotVO;
import jakarta.validation.Validator;
import org.springframework.stereotype.Service;

import java.security.PublicKey;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

@Service
public final class AccessPermissionDecisionService {

    private final Clock clock;
    private final AccessSnapshotFreshnessService freshnessService;
    private final AccessSnapshotCryptography cryptography;
    private final Validator validator;

    public AccessPermissionDecisionService(Clock clock, AccessSnapshotFreshnessService freshnessService,
            AccessSnapshotCryptography cryptography, Validator validator) {
        this.clock = Objects.requireNonNull(clock);
        this.freshnessService = Objects.requireNonNull(freshnessService);
        this.cryptography = Objects.requireNonNull(cryptography);
        this.validator = Objects.requireNonNull(validator);
    }

    /**
     * Evaluates a snapshot using trusted request context. Callers must source tenant, scope, subject, and permission
     * values from authenticated authorization context, source system from an approved mapping, and signing key values
     * from configured trust material.
     */
    public Decision evaluate(SignedAccessSnapshotVO signedSnapshot, String tenantId, String scopeRef,
            String sourceSystem, String subjectRef, String permissionRef, String trustedKeyId,
            String trustedAlgorithm, PublicKey trustedPublicKey) {
        if (!hasText(tenantId) || !hasText(scopeRef) || !hasText(sourceSystem) || !hasText(subjectRef)
                || !hasText(permissionRef)) {
            return Decision.INVALID_REQUEST;
        }
        if (signedSnapshot == null || !validator.validate(signedSnapshot).isEmpty()) {
            return Decision.INVALID_SNAPSHOT;
        }
        if (!cryptography.verify(signedSnapshot, trustedKeyId, trustedAlgorithm, trustedPublicKey)) {
            return Decision.INVALID_SIGNATURE;
        }

        AccessSnapshotPayloadDTO snapshot = signedSnapshot.payload();
        if (!snapshot.tenantId().equals(tenantId) || !snapshot.scopeRef().equals(scopeRef)) {
            return Decision.SCOPE_MISMATCH;
        }

        Instant evaluatedAt = clock.instant();
        AccessSnapshotFreshnessService.Status freshness = freshnessService.evaluate(snapshot, evaluatedAt);
        if (freshness == null) {
            return Decision.INVALID_SNAPSHOT;
        }
        switch (freshness) {
            case CURRENT -> {
            }
            case NOT_YET_VALID -> {
                return Decision.SNAPSHOT_NOT_YET_VALID;
            }
            case EXPIRED -> {
                return Decision.SNAPSHOT_EXPIRED;
            }
            default -> {
                return Decision.INVALID_SNAPSHOT;
            }
        }

        return snapshot.grants().stream().anyMatch(grant -> matches(grant, sourceSystem, subjectRef, permissionRef,
                evaluatedAt))
                ? Decision.GRANTED
                : Decision.DENIED;
    }

    private boolean matches(AccessSnapshotGrantDTO grant, String sourceSystem, String subjectRef,
            String permissionRef, Instant evaluatedAt) {
        return grant.sourceSystem().equals(sourceSystem)
                && grant.subjectRef().equals(subjectRef)
                && grant.permissionRef().equals(permissionRef)
                && !evaluatedAt.isBefore(grant.validFrom())
                && evaluatedAt.isBefore(grant.validUntil());
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public enum Decision {
        GRANTED,
        DENIED,
        SNAPSHOT_NOT_YET_VALID,
        SNAPSHOT_EXPIRED,
        SCOPE_MISMATCH,
        INVALID_REQUEST,
        INVALID_SNAPSHOT,
        INVALID_SIGNATURE
    }
}
