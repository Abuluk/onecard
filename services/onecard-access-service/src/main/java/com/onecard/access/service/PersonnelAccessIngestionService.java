package com.onecard.access.service;

import com.onecard.access.api.dto.AccessPermissionDTO;
import com.onecard.access.api.dto.AccessPermissionStatus;
import com.onecard.access.api.dto.AccessCredentialSnapshotEntryDTO;
import com.onecard.access.api.dto.PersonnelAccessAssignmentDTO;
import com.onecard.access.api.dto.PersonnelAccessSyncBatchDTO;
import com.onecard.access.api.dto.PersonnelAccessSyncBatchVO;
import com.onecard.access.api.dto.PersonnelAccessSyncDTO;
import com.onecard.access.api.dto.PersonnelAccessSyncResultVO;
import com.onecard.access.api.dto.PersonnelAccessSyncStatus;
import com.onecard.access.api.dto.PersonnelEmploymentStatus;
import com.onecard.access.api.dto.PersonnelMasterEventDTO;
import com.onecard.access.mapper.AccessPermissionMapper;
import com.onecard.access.mapper.AccessSnapshotRefreshMapper;
import com.onecard.access.mapper.AccessDoorPolicyMapper;
import com.onecard.access.mapper.PersonnelAccessEventMapper;
import com.onecard.access.mapper.PersonnelCredentialReferenceMapper;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.time.ZoneOffset;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

@Service
public class PersonnelAccessIngestionService {

    private static final String SOURCE_SYSTEM = "hr-master";
    private static final String DIGEST_DOMAIN = "personnel-access-sync-v1\n";

    private final PersonnelAccessEventMapper eventMapper;
    private final AccessPermissionMapper permissionMapper;
    private final AccessSnapshotRefreshMapper refreshMapper;
    private final AccessDoorPolicyMapper doorPolicyMapper;
    private final PersonnelCredentialReferenceMapper credentialReferenceMapper;
    private final AccessCredentialSnapshotService credentialSnapshotService;
    private final AccessSnapshotSigningKeyProvider signingKeyProvider;
    private final AccessSecurityAuditEventService securityAuditService;
    private final PersonnelAccessMappingService mappingService;
    private final AccessPermissionSyncService permissionSyncService;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public PersonnelAccessIngestionService(PersonnelAccessEventMapper eventMapper,
            AccessPermissionMapper permissionMapper, AccessSnapshotRefreshMapper refreshMapper,
            AccessDoorPolicyMapper doorPolicyMapper, PersonnelCredentialReferenceMapper credentialReferenceMapper,
            AccessCredentialSnapshotService credentialSnapshotService,
            AccessSnapshotSigningKeyProvider signingKeyProvider,
            AccessSecurityAuditEventService securityAuditService,
            PersonnelAccessMappingService mappingService,
            AccessPermissionSyncService permissionSyncService, JsonMapper jsonMapper, Clock clock) {
        this.eventMapper = eventMapper;
        this.permissionMapper = permissionMapper;
        this.refreshMapper = refreshMapper;
        this.doorPolicyMapper = doorPolicyMapper;
        this.credentialReferenceMapper = credentialReferenceMapper;
        this.credentialSnapshotService = credentialSnapshotService;
        this.signingKeyProvider = signingKeyProvider;
        this.securityAuditService = securityAuditService;
        this.mappingService = mappingService;
        this.permissionSyncService = permissionSyncService;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Transactional
    public PersonnelAccessSyncBatchVO synchronize(String tenantId, PersonnelAccessSyncBatchDTO batch) {
        if (tenantId == null || tenantId.isBlank() || batch == null || batch.events() == null
                || batch.events().isEmpty() || batch.events().size() > 100) {
            throw new IllegalArgumentException("Tenant and a batch of 1 to 100 personnel events are required");
        }
        List<PersonnelAccessSyncResultVO> results = new ArrayList<>(batch.events().size());
        for (PersonnelAccessSyncDTO item : batch.events()) {
            results.add(synchronizeOne(tenantId, item));
        }
        return new PersonnelAccessSyncBatchVO(results);
    }

    private PersonnelAccessSyncResultVO synchronizeOne(String tenantId, PersonnelAccessSyncDTO item) {
        var event = item.event();
        if (event == null || item.assignments() == null) {
            throw new IllegalArgumentException("Personnel event and desired assignments are required");
        }
        if (event.eventId() == null || event.personId() == null || event.personId().isBlank()
                || event.sourceRevision() < 1 || event.employmentStatus() == null
                || item.assignments().size() > 1000) {
            throw new IllegalArgumentException("Personnel event identity, revision, status, or assignment count is invalid");
        }
        List<PersonnelAccessAssignmentDTO> assignments = item.assignments().stream()
                .sorted(Comparator.comparing(PersonnelAccessAssignmentDTO::scopeRef)
                        .thenComparing(PersonnelAccessAssignmentDTO::permissionRef)
                        .thenComparing(PersonnelAccessAssignmentDTO::validFrom)
                        .thenComparing(PersonnelAccessAssignmentDTO::validUntil))
                .toList();
        ensureUniqueAssignments(assignments);
        String digest = digest(event, assignments);
        var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        long currentRevision = eventMapper.lockCursor(tenantId, SOURCE_SYSTEM, event.personId(), now);
        PersonnelAccessEventMapper.StoredEvent storedEvent = eventMapper.findEvent(tenantId, event.eventId());
        if (storedEvent != null) {
            if (storedEvent.personId().equals(event.personId()) && storedEvent.payloadDigest().equals(digest)) {
                return new PersonnelAccessSyncResultVO(event.eventId(), event.personId(),
                        storedEvent.sourceRevision(), PersonnelAccessSyncStatus.DUPLICATE, 0);
            }
            throw sequenceConflict("PERSONNEL_EVENT_ID_CONFLICT",
                    "Personnel event ID was already used with different content");
        }
        if (event.sourceRevision() <= currentRevision) {
            throw sequenceConflict("PERSONNEL_REVISION_STALE", "Personnel source revision is older than the cursor");
        }
        if (currentRevision > 0 && event.sourceRevision() != currentRevision + 1) {
            throw sequenceConflict("PERSONNEL_REVISION_GAP", "Personnel source revision has a gap");
        }

        List<AccessPermissionDTO> desired = assignments.stream()
                .map(assignment -> mappingService.map(event, assignment, tenantId)).toList();
        Set<String> desiredKeys = new HashSet<>();
        desired.forEach(permission -> desiredKeys.add(permission.permissionRef()));
        List<AccessPermissionDTO> current = permissionMapper.findActiveForSubject(tenantId, SOURCE_SYSTEM,
                event.personId());
        int changes = 0;
        for (AccessPermissionDTO permission : desired) {
            current.stream().filter(previous -> previous.permissionRef().equals(permission.permissionRef())
                    && !previous.scopeRef().equals(permission.scopeRef())).findFirst()
                    .ifPresent(previous -> refreshMapper.requestRefresh(tenantId, previous.scopeRef(), now));
            if (permissionSyncService.synchronize(permission) == AccessPermissionMapper.Decision.APPLIED) changes++;
        }
        for (AccessPermissionDTO permission : current) {
            if (!desiredKeys.contains(permission.permissionRef())) {
                AccessPermissionDTO revoked = new AccessPermissionDTO(tenantId, SOURCE_SYSTEM, event.personId(),
                        permission.permissionRef(), permission.scopeRef(), event.sourceRevision(),
                        permission.validFrom(), permission.validUntil(), AccessPermissionStatus.REVOKED);
                if (permissionSyncService.synchronize(revoked) == AccessPermissionMapper.Decision.APPLIED) changes++;
            }
        }
        refreshCredentialSnapshots(tenantId, event, assignments, now);
        eventMapper.recordApplied(tenantId, SOURCE_SYSTEM, event.personId(), event.eventId(), event.sourceRevision(),
                digest, currentRevision, now);
        return new PersonnelAccessSyncResultVO(event.eventId(), event.personId(), event.sourceRevision(),
                PersonnelAccessSyncStatus.APPLIED, changes);
    }

    private void refreshCredentialSnapshots(String tenantId, PersonnelMasterEventDTO event,
            List<PersonnelAccessAssignmentDTO> desiredAssignments, java.time.Instant changedAt) {
        List<PersonnelCredentialReferenceMapper.CredentialReference> current = credentialReferenceMapper
                .findForPerson(tenantId, SOURCE_SYSTEM, event.personId());
        Set<String> existingScopes = new HashSet<>();
        current.forEach(reference -> existingScopes.add(reference.scopeRef()));
        Set<String> desiredScopes = new HashSet<>();
        if (event.employmentStatus() == PersonnelEmploymentStatus.ACTIVE
                && event.cardCredentialRef() != null && !event.cardCredentialRef().isBlank()) {
            desiredAssignments.forEach(assignment -> desiredScopes.add(assignment.scopeRef()));
        }
        Set<String> scopes = new HashSet<>(existingScopes);
        scopes.addAll(desiredScopes);
        Set<String> changedScopes = new HashSet<>();
        java.time.Instant validFrom = event.hireDate().atStartOfDay(ZoneOffset.UTC).toInstant();
        java.time.Instant validUntil = event.terminationDate() == null
                ? java.time.Instant.parse("9999-12-31T23:59:59Z")
                : event.terminationDate().atStartOfDay(ZoneOffset.UTC).toInstant();
        if (desiredScopes.size() > 0 && !validUntil.isAfter(validFrom)) {
            throw new IllegalArgumentException("Personnel credential validity must end after it begins");
        }
        for (String scopeRef : scopes) {
            if (desiredScopes.contains(scopeRef)) {
                PersonnelCredentialReferenceMapper.CredentialReference previous = current.stream()
                        .filter(reference -> reference.scopeRef().equals(scopeRef)).findFirst().orElse(null);
                if (previous != null && !previous.credentialRef().equals(event.cardCredentialRef())) {
                    securityAuditService.appendCredentialRevocation(tenantId, SOURCE_SYSTEM, event.personId(), scopeRef,
                            previous.credentialRef(), event.sourceRevision(), changedAt);
                }
                boolean changed = credentialReferenceMapper.upsert(tenantId, SOURCE_SYSTEM, event.personId(),
                        scopeRef, event.cardCredentialRef(), validFrom, validUntil, changedAt);
                if (changed) changedScopes.add(scopeRef);
            } else {
                PersonnelCredentialReferenceMapper.CredentialReference previous = current.stream()
                        .filter(reference -> reference.scopeRef().equals(scopeRef)).findFirst().orElse(null);
                if (previous != null && credentialReferenceMapper.delete(tenantId, SOURCE_SYSTEM, event.personId(),
                        scopeRef)) {
                    securityAuditService.appendCredentialRevocation(tenantId, SOURCE_SYSTEM, event.personId(), scopeRef,
                            previous.credentialRef(), event.sourceRevision(), changedAt);
                    changedScopes.add(scopeRef);
                }
            }
        }
        for (String scopeRef : changedScopes) {
            Long ttlSeconds = doorPolicyMapper.findCredentialSnapshotTtlSeconds(tenantId, scopeRef);
            if (ttlSeconds == null) continue;
            if (ttlSeconds <= 0) {
                throw new IllegalStateException("Published door policy must define a positive credential snapshot TTL");
            }
            List<AccessCredentialSnapshotEntryDTO> credentials = credentialReferenceMapper
                    .findForScope(tenantId, SOURCE_SYSTEM, scopeRef).stream()
                    .map(reference -> new AccessCredentialSnapshotEntryDTO(reference.credentialRef(),
                            reference.personId(), "CARD_REFERENCE", false, false, true, reference.validFrom(),
                            reference.validUntil(), null, null))
                    .toList();
            signingKeyProvider.withCurrentKey(tenantId, signingKey -> credentialSnapshotService.createAndStore(tenantId,
                    scopeRef, credentials, Duration.ofSeconds(ttlSeconds), signingKey.keyId(), signingKey.algorithm(),
                    signingKey.privateKey()));
        }
    }

    private void ensureUniqueAssignments(List<PersonnelAccessAssignmentDTO> assignments) {
        Set<String> keys = new HashSet<>();
        for (PersonnelAccessAssignmentDTO assignment : assignments) {
            if (assignment == null || assignment.permissionRef() == null || assignment.scopeRef() == null
                    || assignment.permissionRef().isBlank() || assignment.scopeRef().isBlank()
                    || assignment.validFrom() == null || assignment.validUntil() == null
                    || !assignment.validUntil().isAfter(assignment.validFrom())
                    || !keys.add(assignment.permissionRef())) {
                throw new IllegalArgumentException("Desired personnel assignments must have unique scope and permission pairs");
            }
        }
    }

    private String digest(com.onecard.access.api.dto.PersonnelMasterEventDTO event,
            List<PersonnelAccessAssignmentDTO> assignments) {
        try {
            byte[] payload = jsonMapper.writeValueAsBytes(
                    new CanonicalPersonnelAccessEvent(event.sourceRevision(), event.employmentStatus(),
                            event.hireDate(), event.terminationDate(), event.cardCredentialRef(), assignments));
            byte[] domain = DIGEST_DOMAIN.getBytes(StandardCharsets.US_ASCII);
            byte[] input = new byte[domain.length + payload.length];
            System.arraycopy(domain, 0, input, 0, domain.length);
            System.arraycopy(payload, 0, input, domain.length, payload.length);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input));
        } catch (Exception exception) {
            throw new IllegalStateException("Personnel event digest could not be computed", exception);
        }
    }

    private static PersonnelAccessConflictException sequenceConflict(String code, String message) {
        return new PersonnelAccessConflictException(code, message);
    }

    @JsonPropertyOrder({"sourceRevision", "employmentStatus", "hireDate", "terminationDate", "cardCredentialRef",
            "assignments"})
    private record CanonicalPersonnelAccessEvent(long sourceRevision, PersonnelEmploymentStatus employmentStatus,
            java.time.LocalDate hireDate, java.time.LocalDate terminationDate, String cardCredentialRef,
            List<PersonnelAccessAssignmentDTO> assignments) {
    }
}
