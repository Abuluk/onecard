package com.onecard.access.service;

import com.onecard.access.config.AccessAuditArchiveProperties;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectLockConfigurationRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRetentionRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.ObjectLockEnabled;
import software.amazon.awssdk.services.s3.model.ObjectLockMode;
import software.amazon.awssdk.services.s3.model.ObjectLockRetention;
import software.amazon.awssdk.services.s3.model.ObjectLockRetentionMode;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.io.IOException;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

@Service
public class AccessAuditArchiveObjectStore {

    private final S3Client s3Client;
    private final AccessAuditArchiveProperties properties;

    public AccessAuditArchiveObjectStore(S3Client s3Client, AccessAuditArchiveProperties properties) {
        this.s3Client = s3Client;
        this.properties = properties;
    }

    public StoredArchive putComplianceObject(String objectKey, byte[] content, String contentDigest,
            Instant retainUntil) {
        requireEnabled();
        verifyObjectLockEnabled();
        String versionId;
        try {
            var response = s3Client.putObject(PutObjectRequest.builder()
                    .bucket(properties.bucket())
                    .key(objectKey)
                    .contentType("application/json")
                    .metadata(Map.of("content-sha256", contentDigest))
                    .checksumSHA256(Base64.getEncoder().encodeToString(hexToBytes(contentDigest)))
                    .ifNoneMatch("*")
                    .objectLockMode(ObjectLockMode.COMPLIANCE)
                    .objectLockRetainUntilDate(retainUntil)
                    .build(), RequestBody.fromBytes(content));
            versionId = response.versionId();
        } catch (S3Exception exception) {
            if (exception.statusCode() != 412) throw exception;
            var head = s3Client.headObject(HeadObjectRequest.builder().bucket(properties.bucket()).key(objectKey).build());
            if (!contentDigest.equals(head.metadata().get("content-sha256"))) {
                throw new AccessAuditArchiveException("AUDIT_ARCHIVE_KEY_CONFLICT", HttpStatus.CONFLICT,
                        "An immutable audit archive object already exists with different content", exception);
            }
            versionId = head.versionId();
        }
        if (versionId == null || versionId.isBlank()) {
            throw new AccessAuditArchiveException("AUDIT_ARCHIVE_UNAVAILABLE", HttpStatus.BAD_GATEWAY,
                    "Object Lock archive storage did not return an object version ID");
        }
        verifyRetention(objectKey, versionId, retainUntil);
        return new StoredArchive(objectKey, versionId);
    }

    public byte[] readVersion(String objectKey, String versionId) {
        requireEnabled();
        try (ResponseInputStream<?> stream = s3Client.getObject(GetObjectRequest.builder()
                .bucket(properties.bucket()).key(objectKey).versionId(versionId).build())) {
            return stream.readAllBytes();
        } catch (IOException exception) {
            throw new IllegalStateException("Archived access audit object could not be read", exception);
        }
    }

    private void verifyObjectLockEnabled() {
        var configuration = s3Client.getObjectLockConfiguration(
                GetObjectLockConfigurationRequest.builder().bucket(properties.bucket()).build());
        if (configuration.objectLockConfiguration() == null
                || configuration.objectLockConfiguration().objectLockEnabled() != ObjectLockEnabled.ENABLED) {
            throw new AccessAuditArchiveException("S3_OBJECT_LOCK_REQUIRED", HttpStatus.CONFLICT,
                    "The configured S3 archive bucket must have Object Lock enabled");
        }
    }

    private void verifyRetention(String objectKey, String versionId, Instant requiredUntil) {
        var response = s3Client.getObjectRetention(GetObjectRetentionRequest.builder()
                .bucket(properties.bucket()).key(objectKey).versionId(versionId).build());
        ObjectLockRetention retention = response.retention();
        if (retention == null || retention.mode() != ObjectLockRetentionMode.COMPLIANCE
                || retention.retainUntilDate() == null || retention.retainUntilDate().isBefore(requiredUntil)) {
            throw new AccessAuditArchiveException("S3_OBJECT_LOCK_REQUIRED", HttpStatus.CONFLICT,
                    "The archived object does not have the required COMPLIANCE retention");
        }
    }

    private void requireEnabled() {
        if (!properties.enabled() || properties.bucket() == null || properties.bucket().isBlank()) {
            throw new AccessAuditArchiveException("AUDIT_ARCHIVE_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE,
                    "S3 audit archive is not enabled or its bucket is not configured");
        }
    }

    private static byte[] hexToBytes(String value) {
        if (value == null || value.length() != 64 || !value.matches("^[a-f0-9]{64}$")) {
            throw new IllegalArgumentException("Audit archive SHA-256 digest must be 64 lowercase hexadecimal characters");
        }
        byte[] bytes = new byte[32];
        for (int index = 0; index < bytes.length; index++) {
            bytes[index] = (byte) Integer.parseInt(value.substring(index * 2, index * 2 + 2), 16);
        }
        return bytes;
    }

    public record StoredArchive(String objectKey, String versionId) {
    }
}
