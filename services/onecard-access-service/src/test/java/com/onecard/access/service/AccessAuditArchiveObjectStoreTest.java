package com.onecard.access.service;

import com.onecard.access.config.AccessAuditArchiveProperties;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectLockConfigurationResponse;
import software.amazon.awssdk.services.s3.model.GetObjectLockConfigurationRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRetentionRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRetentionResponse;
import software.amazon.awssdk.services.s3.model.ObjectLockConfiguration;
import software.amazon.awssdk.services.s3.model.ObjectLockEnabled;
import software.amazon.awssdk.services.s3.model.ObjectLockMode;
import software.amazon.awssdk.services.s3.model.ObjectLockRetention;
import software.amazon.awssdk.services.s3.model.ObjectLockRetentionMode;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;

import java.time.Instant;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentCaptor.forClass;

class AccessAuditArchiveObjectStoreTest {

    @Test
    void writesAndVerifiesAComplianceLockedVersionWithSha256Checksum() throws Exception {
        S3Client client = mock(S3Client.class);
        Instant retainUntil = Instant.parse("2036-01-01T00:00:00Z");
        when(client.getObjectLockConfiguration(any(GetObjectLockConfigurationRequest.class)))
                .thenReturn(GetObjectLockConfigurationResponse.builder()
                .objectLockConfiguration(ObjectLockConfiguration.builder()
                        .objectLockEnabled(ObjectLockEnabled.ENABLED).build())
                .build());
        when(client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenReturn(PutObjectResponse.builder().versionId("immutable-version-1").build());
        when(client.getObjectRetention(any(GetObjectRetentionRequest.class))).thenReturn(GetObjectRetentionResponse.builder()
                .retention(ObjectLockRetention.builder().mode(ObjectLockRetentionMode.COMPLIANCE)
                        .retainUntilDate(retainUntil).build())
                .build());
        AccessAuditArchiveObjectStore store = new AccessAuditArchiveObjectStore(client,
                new AccessAuditArchiveProperties(true, null, "us-east-1", "access-audit", null, null));
        byte[] content = "immutable audit batch".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String digest = java.util.HexFormat.of().formatHex(java.security.MessageDigest
                .getInstance("SHA-256").digest(content));

        var result = store.putComplianceObject("access-audit/school-a/batch.json", content, digest, retainUntil);

        assertThat(result.versionId()).isEqualTo("immutable-version-1");
        var request = forClass(PutObjectRequest.class);
        verify(client).putObject(request.capture(), any(RequestBody.class));
        assertThat(request.getValue().objectLockMode()).isEqualTo(ObjectLockMode.COMPLIANCE);
        assertThat(request.getValue().objectLockRetainUntilDate()).isEqualTo(retainUntil);
        assertThat(request.getValue().checksumSHA256()).isEqualTo(Base64.getEncoder().encodeToString(
                java.security.MessageDigest.getInstance("SHA-256").digest(content)));
        assertThat(request.getValue().ifNoneMatch()).isEqualTo("*");
        verify(client).getObjectRetention(any(GetObjectRetentionRequest.class));
    }
}
