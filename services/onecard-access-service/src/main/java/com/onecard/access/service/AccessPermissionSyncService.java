package com.onecard.access.service;

import com.onecard.access.api.dto.AccessPermissionDTO;
import com.onecard.access.mapper.AccessPermissionMapper;
import com.onecard.access.mapper.AccessSnapshotRefreshMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Objects;

@Service
public class AccessPermissionSyncService {

    private final AccessPermissionMapper permissionMapper;
    private final AccessSecurityAuditEventService auditService;
    private final AccessSnapshotRefreshMapper refreshMapper;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public AccessPermissionSyncService(AccessPermissionMapper permissionMapper,
            AccessSecurityAuditEventService auditService, AccessSnapshotRefreshMapper refreshMapper,
            JsonMapper jsonMapper, Clock clock) {
        this.permissionMapper = permissionMapper;
        this.auditService = auditService;
        this.refreshMapper = refreshMapper;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Transactional
    public AccessPermissionMapper.Decision synchronize(AccessPermissionDTO permission) {
        Objects.requireNonNull(permission);
        if (permission.sourceRevision() < 1 || permission.validFrom() == null || permission.validUntil() == null
                || !permission.validUntil().isAfter(permission.validFrom())) {
            throw new IllegalArgumentException("Permission revision and validity window are invalid");
        }
        var changedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        AccessPermissionMapper.Decision decision = permissionMapper.synchronize(permission, digest(permission), changedAt);
        if (decision == AccessPermissionMapper.Decision.APPLIED
                && permission.status() == com.onecard.access.api.dto.AccessPermissionStatus.REVOKED) {
            auditService.appendPermissionRevocation(permission.tenantId(), permission.sourceSystem(),
                    permission.sourceSubjectRef(), permission.permissionRef(), permission.scopeRef(),
                    permission.sourceRevision(), changedAt);
        }
        if (decision == AccessPermissionMapper.Decision.APPLIED) {
            refreshMapper.requestRefresh(permission.tenantId(), permission.scopeRef(), changedAt);
        }
        return decision;
    }

    private String digest(AccessPermissionDTO permission) {
        try {
            byte[] payload = jsonMapper.writeValueAsBytes(permission);
            byte[] domain = "access-permission-v1\n".getBytes(StandardCharsets.US_ASCII);
            byte[] domainSeparatedPayload = new byte[payload.length + domain.length];
            System.arraycopy(domain, 0, domainSeparatedPayload, 0, domain.length);
            System.arraycopy(payload, 0, domainSeparatedPayload, domain.length, payload.length);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(domainSeparatedPayload));
        } catch (Exception exception) {
            throw new IllegalStateException("Permission payload digest could not be computed", exception);
        }
    }
}
