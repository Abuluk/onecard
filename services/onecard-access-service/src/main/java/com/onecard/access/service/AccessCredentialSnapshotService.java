package com.onecard.access.service;

import com.onecard.access.api.dto.AccessCredentialSnapshotEntryDTO;
import com.onecard.access.api.dto.AccessCredentialSnapshotPayloadDTO;
import com.onecard.access.api.dto.SignedAccessCredentialSnapshotVO;
import com.onecard.access.mapper.AccessCredentialSnapshotMapper;
import com.onecard.access.mapper.AccessSnapshotRefreshMapper;
import jakarta.validation.Validator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.security.PrivateKey;
import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@Service
public class AccessCredentialSnapshotService {

    private final AccessCredentialSnapshotMapper mapper;
    private final AccessSnapshotRefreshMapper refreshMapper;
    private final AccessSnapshotCryptography cryptography;
    private final JsonMapper jsonMapper;
    private final Validator validator;
    private final Clock clock;

    public AccessCredentialSnapshotService(AccessCredentialSnapshotMapper mapper,
            AccessSnapshotRefreshMapper refreshMapper,
            AccessSnapshotCryptography cryptography, JsonMapper jsonMapper, Validator validator, Clock clock) {
        this.mapper = mapper;
        this.refreshMapper = refreshMapper;
        this.cryptography = cryptography;
        this.jsonMapper = jsonMapper;
        this.validator = validator;
        this.clock = clock;
    }

    @Transactional
    public SignedAccessCredentialSnapshotVO createAndStore(String tenantId, String scopeRef,
            List<AccessCredentialSnapshotEntryDTO> credentials, Duration maximumValidity, String keyId,
            String signatureAlgorithm, PrivateKey signingKey) {
        return createAndStore(tenantId, scopeRef, credentials, maximumValidity, keyId, signatureAlgorithm,
                signingKey, true);
    }

    public SignedAccessCredentialSnapshotVO createAndStoreForDelivery(String tenantId, String scopeRef,
            List<AccessCredentialSnapshotEntryDTO> credentials, Duration maximumValidity, String keyId,
            String signatureAlgorithm, PrivateKey signingKey) {
        return createAndStore(tenantId, scopeRef, credentials, maximumValidity, keyId, signatureAlgorithm,
                signingKey, false);
    }

    private SignedAccessCredentialSnapshotVO createAndStore(String tenantId, String scopeRef,
            List<AccessCredentialSnapshotEntryDTO> credentials, Duration maximumValidity, String keyId,
            String signatureAlgorithm, PrivateKey signingKey, boolean requestRefresh) {
        if (tenantId == null || tenantId.isBlank() || scopeRef == null || scopeRef.isBlank()
                || maximumValidity == null || maximumValidity.isZero() || maximumValidity.isNegative()
                || credentials == null || signingKey == null) {
            throw new IllegalArgumentException("Tenant, scope, credentials, positive validity, and signing key are required");
        }
        var issuedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        long version = mapper.allocateNextVersion(tenantId, scopeRef, issuedAt);
        var payload = new AccessCredentialSnapshotPayloadDTO(UUID.randomUUID(), tenantId, scopeRef, version,
                issuedAt, issuedAt.plus(maximumValidity), credentials);
        if (!validator.validate(payload).isEmpty()) {
            throw new IllegalArgumentException("Credential snapshot payload is invalid");
        }

        SignedAccessCredentialSnapshotVO signedSnapshot = cryptography.sign(payload, keyId, signatureAlgorithm,
                signingKey);
        try {
            String payloadJson = jsonMapper.writeValueAsString(signedSnapshot);
            mapper.insert(signedSnapshot, payloadJson, clock.instant().truncatedTo(ChronoUnit.MICROS));
            if (requestRefresh) {
                refreshMapper.requestRefresh(tenantId, scopeRef, clock.instant().truncatedTo(ChronoUnit.MICROS));
            }
        } catch (Exception exception) {
            throw new IllegalStateException("Signed credential snapshot could not be stored", exception);
        }
        return signedSnapshot;
    }
}
