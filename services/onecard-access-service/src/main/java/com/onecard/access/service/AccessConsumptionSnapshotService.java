package com.onecard.access.service;

import com.onecard.access.api.dto.AccessConsumptionSnapshotPayloadDTO;
import com.onecard.access.api.dto.SignedAccessConsumptionSnapshotVO;
import com.onecard.access.mapper.AccessConsumptionSnapshotMapper;
import jakarta.validation.Validator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.security.PrivateKey;
import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Service
public class AccessConsumptionSnapshotService {

    private final AccessConsumptionSnapshotMapper mapper;
    private final AccessSnapshotCryptography cryptography;
    private final JsonMapper jsonMapper;
    private final Validator validator;
    private final Clock clock;

    public AccessConsumptionSnapshotService(AccessConsumptionSnapshotMapper mapper,
            AccessSnapshotCryptography cryptography, JsonMapper jsonMapper, Validator validator, Clock clock) {
        this.mapper = mapper;
        this.cryptography = cryptography;
        this.jsonMapper = jsonMapper;
        this.validator = validator;
        this.clock = clock;
    }

    @Transactional
    public SignedAccessConsumptionSnapshotVO createAndStore(String tenantId, String scopeRef, long offlineLimitMinor,
            Duration maximumValidity, String keyId, String signatureAlgorithm, PrivateKey signingKey) {
        if (tenantId == null || tenantId.isBlank() || scopeRef == null || scopeRef.isBlank()
                || offlineLimitMinor < 0 || maximumValidity == null || maximumValidity.isZero()
                || maximumValidity.isNegative() || signingKey == null) {
            throw new IllegalArgumentException("Tenant, scope, nonnegative limit, positive validity, and key are required");
        }
        var issuedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        long version = mapper.allocateNextVersion(tenantId, scopeRef, issuedAt);
        var payload = new AccessConsumptionSnapshotPayloadDTO(UUID.randomUUID(), tenantId, scopeRef, version,
                issuedAt, issuedAt.plus(maximumValidity), offlineLimitMinor);
        if (!validator.validate(payload).isEmpty()) {
            throw new IllegalArgumentException("Consumption snapshot payload is invalid");
        }
        SignedAccessConsumptionSnapshotVO signedSnapshot = cryptography.sign(payload, keyId,
                signatureAlgorithm, signingKey);
        try {
            String payloadJson = jsonMapper.writeValueAsString(signedSnapshot);
            mapper.insert(signedSnapshot, payloadJson, clock.instant().truncatedTo(ChronoUnit.MICROS));
        } catch (Exception exception) {
            throw new IllegalStateException("Signed consumption snapshot could not be stored", exception);
        }
        return signedSnapshot;
    }
}
