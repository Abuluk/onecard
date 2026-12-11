package com.onecard.access.service;

import com.onecard.access.entity.AccessAuditArchive;
import com.onecard.access.mapper.AccessAuditArchiveMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.http.HttpStatus;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AccessAuditArchiveService {

    private static final int MAX_ARCHIVE_RECORDS = 10_000;

    private final AccessAuditArchiveMapper mapper;
    private final AccessAuditArchiveObjectStore objectStore;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public AccessAuditArchiveService(AccessAuditArchiveMapper mapper, AccessAuditArchiveObjectStore objectStore,
            JsonMapper jsonMapper, Clock clock) {
        this.mapper = mapper;
        this.objectStore = objectStore;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Transactional
    public AccessAuditArchive archiveRange(String tenantId, Instant rangeStart, Instant rangeEnd, String requestedBy) {
        validateRange(tenantId, rangeStart, rangeEnd, requestedBy);
        Instant canonicalStart = rangeStart.truncatedTo(ChronoUnit.MICROS);
        Instant canonicalEnd = rangeEnd.truncatedTo(ChronoUnit.MICROS);
        if (!canonicalEnd.isAfter(canonicalStart)) {
            throw new IllegalArgumentException("Audit archive range must span at least one microsecond");
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        AccessAuditArchiveMapper.RetentionPolicy policy = mapper.findRetentionPolicy(now);
        if (policy == null || !"WORM_OBJECT_LOCK".equals(policy.archiveMode())
                || policy.onlineRetentionDays() < 1 || policy.archiveRetentionDays() < 1) {
            throw new AccessAuditArchiveException("AUDIT_ARCHIVE_POLICY_REQUIRED", HttpStatus.CONFLICT,
                    "An effective WORM_OBJECT_LOCK retention policy is required");
        }
        if (canonicalEnd.isAfter(now.minus(policy.onlineRetentionDays(), ChronoUnit.DAYS))) {
            throw new IllegalArgumentException("Audit data must complete its online retention period before archive");
        }

        AccessAuditArchive existing = mapper.findByRange(tenantId, canonicalStart, canonicalEnd);
        if (existing != null) {
            restore(existing);
            return existing;
        }

        ArchivePayload payload = readPayload(tenantId, canonicalStart, canonicalEnd);
        byte[] content = serialize(payload);
        String contentDigest = sha256(content);
        String objectKey = objectKey(tenantId, canonicalStart, canonicalEnd);
        Instant retentionFloor = canonicalEnd.plus(policy.archiveRetentionDays(), ChronoUnit.DAYS);
        Instant retainUntil = roundUpToSecond(retentionFloor.isAfter(now)
                ? retentionFloor : now.plus(1, ChronoUnit.DAYS));
        AccessAuditArchiveObjectStore.StoredArchive stored;
        try {
            stored = objectStore.putComplianceObject(objectKey, content, contentDigest, retainUntil);
        } catch (S3Exception exception) {
            throw new AccessAuditArchiveException("AUDIT_ARCHIVE_UNAVAILABLE", HttpStatus.BAD_GATEWAY,
                    "S3 audit archive upload failed", exception);
        }
        AccessAuditArchive archive = new AccessAuditArchive(UUID.randomUUID(), tenantId, requestedBy, canonicalStart,
                canonicalEnd, payload.recordCount(), contentDigest, stored.objectKey(), stored.versionId(), retainUntil,
                now);
        AccessAuditArchive persisted = mapper.insert(archive);
        if (!persisted.contentDigest().equals(contentDigest)) {
            throw new AccessAuditArchiveException("AUDIT_ARCHIVE_KEY_CONFLICT", HttpStatus.CONFLICT,
                    "Audit archive metadata conflicts with the uploaded object");
        }
        return persisted;
    }

    @Transactional(readOnly = true)
    public ArchiveRestoration restore(String tenantId, UUID archiveId) {
        if (tenantId == null || tenantId.isBlank() || archiveId == null) {
            throw new IllegalArgumentException("Tenant and archive ID are required");
        }
        AccessAuditArchive archive = mapper.findById(tenantId, archiveId);
        if (archive == null) {
            throw new AccessAuditArchiveException("NOT_FOUND", HttpStatus.NOT_FOUND,
                    "Audit archive was not found");
        }
        return restore(archive);
    }

    @Transactional(readOnly = true)
    public AccessAuditArchive find(String tenantId, UUID archiveId) {
        if (tenantId == null || tenantId.isBlank() || archiveId == null) {
            throw new IllegalArgumentException("Tenant and archive ID are required");
        }
        AccessAuditArchive archive = mapper.findById(tenantId, archiveId);
        if (archive == null) {
            throw new AccessAuditArchiveException("NOT_FOUND", HttpStatus.NOT_FOUND,
                    "Audit archive was not found");
        }
        return archive;
    }

    @Transactional(readOnly = true)
    public ArchivePage search(String tenantId, int page, int size) {
        if (tenantId == null || tenantId.isBlank() || page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException("Tenant and bounded archive page parameters are required");
        }
        int offset;
        try {
            offset = Math.multiplyExact(page, size);
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException("Archive page offset is too large", exception);
        }
        return new ArchivePage(mapper.count(tenantId), page, size, mapper.findPage(tenantId, size, offset));
    }

    private ArchiveRestoration restore(AccessAuditArchive archive) {
        byte[] content;
        try {
            content = objectStore.readVersion(archive.objectKey(), archive.objectVersionId());
        } catch (S3Exception exception) {
            throw new AccessAuditArchiveException("AUDIT_ARCHIVE_UNAVAILABLE", HttpStatus.BAD_GATEWAY,
                    "S3 audit archive read failed", exception);
        }
        if (!archive.contentDigest().equals(sha256(content))) {
            throw new AccessAuditArchiveException("AUDIT_ARCHIVE_DIGEST_MISMATCH", HttpStatus.CONFLICT,
                    "Archived audit content digest does not match its metadata");
        }
        try {
            ArchivePayload payload = jsonMapper.readValue(content, ArchivePayload.class);
            if (!archive.tenantId().equals(payload.tenantId())
                    || !archive.rangeStart().equals(payload.rangeStart())
                    || !archive.rangeEnd().equals(payload.rangeEnd())
                    || archive.recordCount() != payload.recordCount()) {
                throw new IllegalStateException("Archived audit content does not match its metadata range");
            }
            return new ArchiveRestoration(archive.archiveId(), archive.contentDigest(), payload);
        } catch (Exception exception) {
            if (exception instanceof IllegalStateException illegalStateException) throw illegalStateException;
            throw new IllegalStateException("Archived audit content could not be decoded", exception);
        }
    }

    private ArchivePayload readPayload(String tenantId, Instant rangeStart, Instant rangeEnd) {
        int queryLimit = MAX_ARCHIVE_RECORDS + 1;
        List<Map<String, Object>> securityEvents = mapper.findSecurityEvents(tenantId, rangeStart, rangeEnd,
                queryLimit);
        List<Map<String, Object>> policyEvents = mapper.findPolicyEvents(tenantId, rangeStart, rangeEnd, queryLimit);
        List<Map<String, Object>> deliveryEvents = mapper.findDeliveryEvents(tenantId, rangeStart, rangeEnd,
                queryLimit);
        long recordCount = (long) securityEvents.size() + policyEvents.size() + deliveryEvents.size();
        if (recordCount > MAX_ARCHIVE_RECORDS) {
            throw new IllegalArgumentException("Audit archive window exceeds the 10000-record batch limit");
        }
        if (recordCount == 0) throw new IllegalArgumentException("The audit archive window contains no records");
        return new ArchivePayload(tenantId, rangeStart, rangeEnd, securityEvents, policyEvents, deliveryEvents);
    }

    private byte[] serialize(ArchivePayload payload) {
        try {
            return jsonMapper.writeValueAsBytes(payload);
        } catch (Exception exception) {
            throw new IllegalStateException("Audit archive content could not be serialized", exception);
        }
    }

    private static void validateRange(String tenantId, Instant rangeStart, Instant rangeEnd, String requestedBy) {
        if (tenantId == null || !tenantId.matches("^[A-Za-z0-9][A-Za-z0-9._:-]{0,63}$") || requestedBy == null
                || !requestedBy.matches("^[A-Za-z0-9][A-Za-z0-9._:-]{0,127}$") || rangeStart == null || rangeEnd == null
                || !rangeEnd.isAfter(rangeStart)) {
            throw new IllegalArgumentException("Tenant, authenticated caller, and an ordered audit archive range are required");
        }
    }

    private static Instant roundUpToSecond(Instant value) {
        Instant truncated = value.truncatedTo(ChronoUnit.SECONDS);
        return value.equals(truncated) ? value : truncated.plusSeconds(1);
    }

    private static String objectKey(String tenantId, Instant rangeStart, Instant rangeEnd) {
        return "access-audit/" + tenantId + "/" + sha256((tenantId + "\n" + rangeStart + "\n" + rangeEnd)
                .getBytes(StandardCharsets.UTF_8)) + ".json";
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable for audit archive integrity", exception);
        }
    }

    public record ArchivePayload(String tenantId, Instant rangeStart, Instant rangeEnd,
            List<Map<String, Object>> securityEvents, List<Map<String, Object>> policyEvents,
            List<Map<String, Object>> deliveryEvents) {
        public int recordCount() {
            return securityEvents.size() + policyEvents.size() + deliveryEvents.size();
        }
    }

    public record ArchiveRestoration(UUID archiveId, String contentDigest, ArchivePayload payload) {
    }

    public record ArchivePage(long total, int page, int size, List<AccessAuditArchive> records) {
    }
}
