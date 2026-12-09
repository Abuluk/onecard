package com.onecard.access.service;

import com.onecard.access.api.dto.SignedAccessSnapshotVO;
import com.onecard.access.mapper.AccessSnapshotMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.security.PrivateKey;
import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;

@Service
public class AccessSnapshotService {

    private final AccessSnapshotMapper snapshotMapper;
    private final AccessSnapshotBuilder snapshotBuilder;
    private final AccessSnapshotCryptography cryptography;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public AccessSnapshotService(AccessSnapshotMapper snapshotMapper, AccessSnapshotBuilder snapshotBuilder,
            AccessSnapshotCryptography cryptography, JsonMapper jsonMapper, Clock clock) {
        this.snapshotMapper = snapshotMapper;
        this.snapshotBuilder = snapshotBuilder;
        this.cryptography = cryptography;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Transactional
    public SignedAccessSnapshotVO createAndStore(String tenantId, String scopeRef, Duration maximumOfflineValidity,
            String keyId, String signatureAlgorithm, PrivateKey signingKey) {
        long version = snapshotMapper.allocateNextVersion(tenantId, scopeRef,
                clock.instant().truncatedTo(ChronoUnit.MICROS));
        var payload = snapshotBuilder.build(tenantId, scopeRef, version, maximumOfflineValidity);
        SignedAccessSnapshotVO signedSnapshot = cryptography.sign(payload, keyId, signatureAlgorithm, signingKey);
        try {
            String payloadJson = jsonMapper.writeValueAsString(signedSnapshot);
            snapshotMapper.insert(signedSnapshot, payloadJson, clock.instant().truncatedTo(ChronoUnit.MICROS));
        } catch (Exception exception) {
            throw new IllegalStateException("Signed access snapshot could not be stored", exception);
        }
        return signedSnapshot;
    }
}
