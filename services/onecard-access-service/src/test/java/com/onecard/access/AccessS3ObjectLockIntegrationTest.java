package com.onecard.access;

import com.onecard.access.config.AccessAuditArchiveProperties;
import com.onecard.access.service.AccessAuditArchiveObjectStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.DeleteBucketRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccessS3ObjectLockIntegrationTest {

    @Test
    @EnabledIfEnvironmentVariable(named = "PHASE7_S3_OBJECT_LOCK_ENDPOINT", matches = "^https?://.+")
    void createsReadsAndEnforcesAComplianceLockedObjectVersion() throws Exception {
        String endpoint = requiredEnvironment("PHASE7_S3_OBJECT_LOCK_ENDPOINT");
        String accessKey = requiredEnvironment("PHASE7_S3_OBJECT_LOCK_ACCESS_KEY");
        String secretKey = requiredEnvironment("PHASE7_S3_OBJECT_LOCK_SECRET_KEY");
        String bucket = "phase7-lock-" + UUID.randomUUID().toString().replace("-", "");
        S3Client client = S3Client.builder()
                .endpointOverride(URI.create(endpoint))
                .region(Region.of("us-east-1"))
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey)))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
                .build();
        String objectKey = "object-lock-contract/" + UUID.randomUUID() + ".json";
        byte[] content = "phase7 object lock compliance test".getBytes(StandardCharsets.UTF_8);
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        Instant retainUntil = Instant.now().truncatedTo(ChronoUnit.SECONDS).plusSeconds(8);
        try {
            client.createBucket(CreateBucketRequest.builder().bucket(bucket).objectLockEnabledForBucket(true).build());
            AccessAuditArchiveObjectStore store = new AccessAuditArchiveObjectStore(client,
                    new AccessAuditArchiveProperties(true, endpoint, "us-east-1", bucket, accessKey, secretKey));

            var stored = store.putComplianceObject(objectKey, content, digest, retainUntil);
            String versionId = stored.versionId();
            assertThat(store.readVersion(objectKey, versionId)).isEqualTo(content);
            assertThatThrownBy(() -> client.deleteObject(DeleteObjectRequest.builder().bucket(bucket)
                    .key(objectKey).versionId(versionId).build()))
                    .isInstanceOf(S3Exception.class);

            long waitMillis = Math.max(0, Duration.between(Instant.now(), retainUntil.plusSeconds(1)).toMillis());
            Thread.sleep(waitMillis);
            client.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(objectKey).versionId(versionId).build());
            client.deleteBucket(DeleteBucketRequest.builder().bucket(bucket).build());
        } finally {
            client.close();
        }
    }

    private static String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " is required");
        return value;
    }
}
